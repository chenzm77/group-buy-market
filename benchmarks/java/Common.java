package bench;

import com.zaxxer.hikari.HikariDataSource;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.IntPredicate;
import java.lang.management.ManagementFactory;

public class Common {
    public static final Path OUT = Path.of(System.getenv("BENCH_RESULTS"));
    public static final boolean QUICK = "1".equals(System.getenv("QUICK"));

    public static HikariDataSource pool() {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(System.getenv("INVENTORY_TEST_JDBC_URL"));
        ds.setUsername("bench");
        ds.setPassword(System.getenv("BENCH_PASSWORD"));
        ds.setMaximumPoolSize(16);
        return ds;
    }

    public static PrintWriter file(String name) throws IOException {
        PrintWriter out = new PrintWriter(Files.newBufferedWriter(OUT.resolve(name+".csv")),true);
        out.println("mode,round,workers,requests,ok,rejected,seconds,ok_per_s,p50_ms,p95_ms,p99_ms,max_ms,jvm_cores,loads,lock_waits,wait_ms,deadlocks");
        return out;
    }

    // Timed closed loop or fixed count. All workers start behind one gate.
    public record Sample(int ok,int rejected,double elapsed,double cpu,long[] times) {
        public double pct(double q) {return times[(int)Math.ceil(q*times.length)-1]/1e6;}
        public void save(PrintWriter w,String mode,int round,int workers,int loads,long... lock) {
            w.printf(Locale.ROOT,"%s,%d,%d,%d,%d,%d,%.5f,%.2f,%.4f,%.4f,%.4f,%.4f,%.3f,%d,%d,%d,%d%n",
                mode,round,workers,times.length,ok,rejected,elapsed,ok/elapsed,pct(.5),pct(.95),pct(.99),pct(1),cpu/elapsed,loads,
                lock.length>0?lock[0]:-1,lock.length>0?lock[1]:-1,lock.length>2?lock[2]:-1);
            if(w.checkError()) throw new UncheckedIOException(new IOException("CSV write failed"));
        }
    }
    public static Sample run(int workers,int count,int millis,IntPredicate work) throws Exception {
        var os=(com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean();
        var gate=new CountDownLatch(1);
        var ready=new CountDownLatch(workers);
        var end=new AtomicLong();
        var ok=new LongAdder();
        var tasks=new ArrayList<Future<long[]>>();
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            for(int worker=0;worker<workers;worker++){
                int id=worker;
                tasks.add(pool.submit(()->{
                    long[] lat=new long[1024];
                    int n=0;
                    ready.countDown();
                    gate.await();
                    for(int i=id;count>0 ? i<count : System.nanoTime()<end.get();i+=workers){
                        long t=System.nanoTime();
                        boolean success=work.test(i);
                        long dt=System.nanoTime()-t;
                        if(success) ok.increment();
                        if(n==lat.length) lat=Arrays.copyOf(lat,n*2);
                        lat[n++]=dt;
                    }
                    return Arrays.copyOf(lat,n);
                }));
            }
            ready.await();
            long cpu=os.getProcessCpuTime(), start=System.nanoTime();
            end.set(start+millis*1000000L);
            gate.countDown();
            var samples=new ArrayList<long[]>();
            for(var task:tasks) samples.add(task.get(180,TimeUnit.SECONDS));
            double elapsed=(System.nanoTime()-start)/1e9;
            double cores=(os.getProcessCpuTime()-cpu)/1e9;
            long[] times=samples.stream().flatMapToLong(Arrays::stream).sorted().toArray();
            return new Sample(ok.intValue(),times.length-ok.intValue(),elapsed,cores,times);
        }
    }
}
