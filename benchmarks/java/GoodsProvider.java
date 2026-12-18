package com.github.chenzm77.goods.infrastructure.cache;

import com.github.chenzm77.cache.RedisCacheEntries;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import org.apache.dubbo.config.*;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.redisson.api.RedissonClient;
import java.nio.file.*;
import java.time.Instant;

@SpringJUnitConfig(GoodsBench.Db.class)
class GoodsProvider {
    @Autowired GoodsBench.CountingRepository repo;
    @Autowired DataSourceTransactionManager tx;
    @Autowired RedissonClient redis;
    @Test void serve()throws Exception{
        var cache=new RedisProductDetailCache(new RedisCacheEntries(redis),repo,tx,4);
        for(long i=1;i<=100;i++) cache.requireSpu(i);
        var control=Path.of(System.getenv("BENCH_CONTROL"));
        System.setProperty("DUBBO_IP_TO_BIND","localhost.");
        System.setProperty("DUBBO_IP_TO_REGISTRY","localhost.");
        var framework=new FrameworkModel();
        var service=new ServiceConfig<GoodsProbe>(framework.newApplication().getDefaultModule());
        try{
            var app=new ApplicationConfig("goods-benchmark");
            app.setQosEnable(false);
            service.setApplication(app);
            service.setRegistry(new RegistryConfig("N/A"));
            var protocol=new ProtocolConfig("dubbo",-1);
            // Dubbo treats the literal 127.* as auto-detection. Require a loopback-only FQDN.
            String host="localhost.";
            for(var ip:java.net.InetAddress.getAllByName(host)){
                if(!ip.isLoopbackAddress()) throw new IllegalStateException("loopback required");
            }
            protocol.setHost(host);
            service.setProtocol(protocol);
            service.setScope("remote");
            service.setInterface(GoodsProbe.class);
            service.setVersion("1.0.0");
            service.setRef(new GoodsProbe(){
                public String echo(ProductDetailRequestDTO dto){
                    if(dto.getSpuId()<1 || dto.getSpuId()>100)throw new IllegalArgumentException();
                    return "ok-"+dto.getSpuId();
                }
                public String snapshot(ProductDetailRequestDTO dto){
                    String response=echo(dto);
                    var spu=cache.requireSpu(dto.getSpuId());
                    if(!spu.getId().equals(dto.getSpuId()) || spu.getSkus().size()!=2)throw new IllegalStateException();
                    return response;
                }
            });
            service.export();
            Files.writeString(control.resolve("port"),Integer.toString(service.getExportedUrls().getFirst().getPort()));
            Instant until=Instant.now().plusSeconds(600);
            while(!Files.exists(control.resolve("stop")) && Instant.now().isBefore(until))Thread.sleep(300);
        }finally{
            service.unexport();
            framework.destroy();
        }
    }
}
