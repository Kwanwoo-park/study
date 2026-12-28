package spring.study.payment;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class PaymentTestSupport {
    private PaymentTestSupport() {}

    public static <T> List<T> together(Callable<T> first, Callable<T> second) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<T> a = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return first.call();
            });
            Future<T> b = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }
}
