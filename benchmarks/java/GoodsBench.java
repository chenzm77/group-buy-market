package com.github.chenzm77.goods.infrastructure.cache;

import bench.Common;
import static bench.Common.*;
import com.github.chenzm77.cache.RedisCacheEntries;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import com.github.chenzm77.goods.infrastructure.adapter.repository.ProductRepositoryImpl;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpuMapper;
import com.github.chenzm77.goods.infrastructure.util.segment.SegmentIdGenerator;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.annotation.*;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(GoodsBench.Db.class)
class GoodsBench {
    @Configuration
    @MapperScan(basePackageClasses=SpuMapper.class)
    static class Db {
        @Bean DataSource dataSource(){return pool();}
        @Bean DataSourceTransactionManager tx(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean SqlSessionFactory sqlSessionFactory(DataSource ds)throws Exception{
            var f=new SqlSessionFactoryBean();
            f.setDataSource(ds);
            f.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath:mybatis/mapper/*Mapper.xml"));
            return f.getObject();
        }
        @Bean SegmentIdGenerator ids(){return new SegmentIdGenerator(null);} // read-only
        @Bean CountingRepository products(){return new CountingRepository();}
        @Bean(destroyMethod="shutdown") RedissonClient redisson(){
            Config c=new Config();
            c.useSingleServer().setAddress(System.getenv("GOODS_TEST_REDIS_URL"));
            return Redisson.create(c);
        }
    }
    static class CountingRepository extends ProductRepositoryImpl {
        final AtomicInteger loads=new AtomicInteger();
        volatile int delay;
        volatile Runnable afterRead=()->{};
        @Override public Spu findById(Long id){
            loads.incrementAndGet();
            Spu s=super.findById(id);
            afterRead.run();
            if(delay>0) try{Thread.sleep(delay);}catch(InterruptedException e){throw new IllegalStateException(e);}
            return s;
        }
    }

    @Autowired CountingRepository repo;
    @Autowired DataSourceTransactionManager tx;
    @Autowired RedissonClient redis;
    RedisProductDetailCache cache;
    TransactionTemplate read;
    final JsonMapper json=JsonMapper.builder().visibility(PropertyAccessor.ALL,JsonAutoDetect.Visibility.NONE)
            .visibility(PropertyAccessor.FIELD,JsonAutoDetect.Visibility.ANY).build();
    Spu load(long id){return read.execute(s->repo.findById(id));}
    Spu plain(long id){
        var bucket=redis.<String>getBucket("plain:"+id,StringCodec.INSTANCE);
        try{
            String data=bucket.get();
            if(data!=null) return json.readValue(data,Spu.class);
            var s=load(id);
            bucket.set(json.writeValueAsString(s),java.time.Duration.ofHours(1));
            return s;
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    boolean query(String mode,long id){
        try{
            Spu s=switch(mode){
                case "mysql" -> load(id);
                case "plain" -> plain(id);
                default -> cache.requireSpu(id);
            };
            if(s.getId()!=id || s.getSkus().size()!=2 || s.getSpecKeys().size()!=1 ||
                s.getSpecKeys().getFirst().getValues().size()!=2 || !s.getName().equals("运动鞋-"+id))
                throw new AssertionError("incomplete snapshot "+id);
            return true;
        }catch(AppException e){
            if(!ResponseCode.PRODUCT_DETAIL_BUSY.getCode().equals(e.getCode())) throw e;
            return false;
        }
    }
    void clear(long id){
        cache.invalidate(id);
        redis.getBucket("plain:"+id).delete();
    }
    @Test void measure()throws Exception{
        cache=new RedisProductDetailCache(new RedisCacheEntries(redis),repo,tx,4);
        read=new TransactionTemplate(tx);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
        read.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        read.setTimeout(2);
        try(var w=file("goods")){
            for(int i=1;i<=100;i++){clear(i);query("token",i);query("plain",i);}
            var modes=new ArrayList<>(List.of("mysql","plain","token"));
            for(String m:modes) run(16,0,QUICK?150:3000,i->query(m,1+i%100));
            for(int r=1;r<=(QUICK?1:3);r++){
                Collections.rotate(modes,1);
                for(int n:QUICK?new int[]{16}:new int[]{10,50,100,200,500}){
                    for(String m:modes){
                        repo.loads.set(0);
                        var sample=run(n,0,QUICK?250:5000,i->query(m,1+(i*37L)%100));
                        sample.save(w,m,r,n,repo.loads.get());
                    }
                }
            }
            for(int r=1;r<=(QUICK?1:10);r++){
                for(int delay: new int[]{0,50,500}){
                    for(String m:r%2==0?List.of("plain","token"):List.of("token","plain")){
                        if(delay==500 && m.equals("plain")) continue;
                        clear(110);
                        repo.loads.set(0);
                        repo.delay=delay;
                        int n=QUICK?30:500;
                        var sample=run(n,n,0,i->query(m,110));
                        sample.save(w,"burst_"+m+"_"+delay,r,n,repo.loads.get());
                    }
                }
            }
        }
        repo.delay=0;
        try(var w=new java.io.PrintWriter(OUT.resolve("stale.csv").toFile())){
            w.println("mode,repetitions,stale");
            for(String m:List.of("plain","token")) stale(m,w);
        }
    }

    // Freeze an old snapshot inside its read transaction, then commit the new price and invalidate.
    void stale(String m,java.io.PrintWriter w)throws Exception{
        var db=new JdbcTemplate(tx.getDataSource());
        int stale=0, rounds=QUICK?1:30;
        LongFunction<Spu> get=m.equals("plain")?this::plain:cache::requireSpu;
        for(long id=200;id<200+rounds;id++){
            long k=id;
            clear(id);
            var paused=new CountDownLatch(1);
            var resume=new CountDownLatch(1);
            repo.afterRead=()->{
                paused.countDown();
                try{if(!resume.await(5,TimeUnit.SECONDS))throw new AssertionError();}
                catch(InterruptedException e){throw new IllegalStateException(e);}
            };
            try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
                var old=pool.submit(()->get.apply(k));
                try{
                    assertTrue(paused.await(5,TimeUnit.SECONDS));
                    repo.afterRead=()->{};
                    assertEquals(2,db.update("update sku set price=8000 where spu_id=?",id));
                    clear(id);
                    assertEquals(8000L,get.apply(k).getSkus().getFirst().getPrice());
                }finally{resume.countDown();}
                assertNotEquals(8000L,old.get().getSkus().getFirst().getPrice());
                if(get.apply(k).getSkus().getFirst().getPrice()!=8000L)stale++;
            }finally{
                db.update("update sku set price=9900+100*mod(id,2) where spu_id=?",id);
                clear(id);
            }
        }
        w.println(m+","+rounds+","+stale);
        assertEquals(m.equals("plain")?rounds:0,stale);
    }
}
