package com.github.chenzm77.inventory.trigger.persistence;

import static bench.Common.*;
import static org.junit.jupiter.api.Assertions.*;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.context.annotation.*;
import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;
import java.io.PrintWriter;

@SpringJUnitConfig(InventoryBench.Database.class)
class InventoryBench {
    @Configuration
    static class Database extends InventoryReservationMySqlTest.Database {
        @Bean @Override DataSource dataSource(){return pool();}
    }
    @Autowired DataSource ds;
    @Autowired InventoryApplicationService inv;
    JdbcTemplate db;
    long seq=System.currentTimeMillis()*1000;
    long base(){return seq+=100000;}
    long counter(String name){
        return Long.parseLong(db.queryForObject("SHOW GLOBAL STATUS LIKE '"+name+"'",(rs,i)->rs.getString(2)));
    }
    long[] locks(){return new long[]{counter("Innodb_row_lock_waits"),counter("Innodb_row_lock_time")};}
    long[] delta(long[] before){
        var after=locks();
        for(int i=0;i<after.length;i++)after[i]-=before[i];
        return after;
    }
    boolean attempt(long order,long spu,long sku,Long activity){
        var item=TryReserveOrderInventoryItemDTO.builder().skuId(sku).quantity(1).build();
        var req=TryReserveOrderInventoryRequestDTO.builder().spuId(spu).orderId(order)
                .activityId(activity).items(List.of(item)).build();
        try{
            var result=inv.tryReserveOrderInventory(req);
            assertEquals("RESERVED",result.getStatus());
            assertEquals(order,result.getOrderId());
            return true;
        }catch(AppException e){
            if(e.getCode().equals(ResponseCode.STOCK_INSUFFICIENT.getCode()))return false;
            throw e;
        }
    }
    int sum(String sql,long id,int n){
        return db.queryForObject(sql,Integer.class,id,id+n);
    }
    void batch(PrintWriter w,String mode,int round,int workers,int n,int skus,int units)throws Exception{
        long b=base();
        boolean duplicate=mode.equals("duplicate");
        for(int i=0;i<skus;i++)inv.setSkuStock(new SetSkuStockCommandDTO(b+i,units/skus));
        long[] start=locks();
        var sample=run(workers,n,0,i->attempt(duplicate?b:b+i,b,b+i%skus,null));
        long[] diff=delta(start);
        int expected=duplicate?1:Math.min(units,n);
        int rows=sum("select count(*) from t_order_inventory where order_id>=? and order_id<?",b,n);
        int items=sum("select sum(quantity) from t_order_inventory_item where order_id>=? and order_id<?",b,n);
        int locked=sum("select sum(locked_stock) from t_sku_stock where sku_id>=? and sku_id<?",b,skus);
        int available=sum("select sum(available_stock) from t_sku_stock where sku_id>=? and sku_id<?",b,skus);
        assertEquals(expected,rows);
        assertEquals(expected,items);
        assertEquals(expected,locked);
        assertEquals(units-expected,available);
        assertEquals(duplicate?n:expected,sample.ok());
        assertEquals(0,sum("select count(*) from t_sku_stock where sku_id>=? and sku_id<? and (available_stock<0 or available_stock+locked_stock<>total_stock)",b,skus));
        sample.save(w,mode,round,workers,-1,diff);
        audit.printf("%s,%d,%d,%d,%d,%d,%d,%d,%d,%d%n",mode,round,units,skus,n,sample.ok(),rows,items,locked,available);
    }
    PrintWriter audit;
    @Test void measure()throws Exception{
        ((ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger("com.github.chenzm77.inventory")).setLevel(ch.qos.logback.classic.Level.WARN);
        db=new JdbcTemplate(ds);
        assertEquals("REPEATABLE-READ",db.queryForObject("select @@transaction_isolation",String.class));
        try(var w=file("inventory");var facts=new PrintWriter(OUT.resolve("stock.csv").toFile())){
            audit=facts;
            audit.println("mode,round,initial,skus,requests,accepted,reservations,detail_units,locked,available");
            batch(w,"warmup",0,16,QUICK?40:1000,10,2000);
            int n=QUICK?100:3000;
            for(int r=1;r<=(QUICK?1:3);r++){
                for(int skus:r%2==1?new int[]{1,100}:new int[]{100,1})
                    batch(w,skus==1?"hot":"spread",r,32,n,skus,n*2);
            }
            batch(w,"rush",1,64,QUICK?100:10000,1,QUICK?10:1000);
            batch(w,"duplicate",1,64,QUICK?50:500,1,1000);
            race(w);
        }
    }
    void race(PrintWriter w)throws Exception{
        int n=QUICK?10:1000;
        long b=base();
        inv.setSkuStock(new SetSkuStockCommandDTO(b,n));
        inv.initializeActivityQuotas(b,Map.of(b,n));
        long[] start=locks();
        var committed=new java.util.concurrent.atomic.AtomicInteger();
        // Workers 2k and 2k+1 synchronise for each pair, including the last partial batch.
        var pairs=java.util.stream.IntStream.range(0,n).mapToObj(i->new CountDownLatch(2)).toList();
        var sample=run(16,n*2,0,i->{
            int pair=i/2;
            long id=b+pair;
            var gate=pairs.get(pair);
            gate.countDown();
            try{assertTrue(gate.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){throw new IllegalStateException(e);}
            if(i%2==0){
                inv.cancelOrderCreation(OrderCreationAbortedEventMessage.builder().orderId(id).build());
            }else{
                try{assertTrue(attempt(id,b,b,b));committed.incrementAndGet();}
                catch(AppException e){assertEquals(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),e.getCode());}
            }
            return true;
        });
        sample.save(w,"race",1,16,-1,delta(start));
        int canceled=sum("select count(*) from t_order_inventory where order_id>=? and order_id<? and status='CREATION_CANCELLED'",b,n);
        assertEquals(n,canceled);
        for(int i=0;i<n;i++){
            long id=b+i;
            var err=assertThrows(AppException.class,()->attempt(id,b,b,b));
            assertEquals(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),err.getCode());
        }
        int stock=db.queryForObject("select locked_stock from t_sku_stock where sku_id=?",Integer.class,b);
        int quota=db.queryForObject("select locked_quota from t_activity_quota where activity_id=?",Integer.class,b);
        assertEquals(0,stock);
        assertEquals(0,quota);
        assertEquals(n,db.queryForObject("select available_stock from t_sku_stock where sku_id=?",Integer.class,b));
        assertEquals(n,db.queryForObject("select available_quota from t_activity_quota where activity_id=?",Integer.class,b));
        java.nio.file.Files.writeString(OUT.resolve("races.csv"),
            "pairs,try_first,cancel_first,cancelled,rejected_late_try,locked_stock,locked_quota\n"+
            n+","+committed.get()+","+(n-committed.get())+","+canceled+","+n+","+stock+","+quota+"\n");
    }
}
