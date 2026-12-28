package spring.study.common.trace;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** A scope is always closed on its owning thread. Only the opaque UUID crosses thread/process boundaries. */
@Component
public final class TraceFlow {
    private static final int CAPACITY = 1500;
    private static final int BATCH_SIZE = 500;
    public enum Stage { HTTP, OUTBOX_COMMIT, KAFKA_SEND, KAFKA_CHAT, KAFKA_NOTIFICATION, CHAT_DB, REDIS_CHECK, WEBSOCKET, REDIS_MARK, REDIS_PUBLISH }
    public enum Result { OK, FAILED, SKIPPED, DUPLICATE, NO_SUBSCRIBERS, RETRY, DEAD_LETTER }
    public record Step(String traceId, long at, Stage stage, Result result, long elapsedMs) {}

    private final ThreadLocal<Scope> current = new ThreadLocal<>();
    private final ArrayBlockingQueue<Step> pending = new ArrayBlockingQueue<>(CAPACITY);
    private final AtomicLong dropped = new AtomicLong();

    public final class Scope implements AutoCloseable {
        private final Scope parent;
        private final String id;
        private boolean linked;

        private Scope(String id) {
            this.id = id;
            parent = current.get();
            current.set(this);
        }

        public void http(long started, boolean failed) {
            if (linked || failed) add(id, started, Stage.HTTP, failed ? Result.FAILED : Result.OK);
        }

        @Override
        public void close() {
            if (parent == null) current.remove();
            else current.set(parent);
        }
    }

    public Scope open(String id) {
        return new Scope(id);
    }

    public String link() {
        Scope scope = current.get();
        if (scope == null || scope.id == null) return UUID.randomUUID().toString();
        scope.linked = true;
        return scope.id;
    }

    public void outbox(String id, long started) {
        if (TransactionSynchronizationManager.isActualTransactionActive() && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    add(id, started, Stage.OUTBOX_COMMIT, status == STATUS_COMMITTED ? Result.OK : Result.FAILED);
                }
            });
        } else add(id, started, Stage.OUTBOX_COMMIT, Result.OK);
    }

    public Result measure(Stage stage, Supplier<Result> operation) {
        long started = System.currentTimeMillis();
        Result result = Result.FAILED;
        try {
            result = operation.get();
            return result;
        } finally {
            add(started, stage, result);
        }
    }

    public void run(Stage stage, Runnable operation) {
        measure(stage, () -> {
            operation.run();
            return Result.OK;
        });
    }

    public void add(long started, Stage stage, Result result) {
        Scope scope = current.get();
        if (scope != null) add(scope.id, started, stage, result);
    }

    public void add(String id, long started, Stage stage, Result result) {
        if (id != null && !pending.offer(new Step(id, started, stage, result, Math.max(0, System.currentTimeMillis() - started))))
            dropped.incrementAndGet();
    }

    public List<Step> drain() {
        ArrayList<Step> steps = new ArrayList<>();
        pending.drainTo(steps, BATCH_SIZE);
        return steps;
    }

    public long dropped() {
        return dropped.get();
    }
}
