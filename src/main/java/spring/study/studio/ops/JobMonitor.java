package spring.study.studio.ops;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Aspect
@Component
@Order(10)
public class JobMonitor {
    static final Set<String> MANUAL = Set.of("SystemResourceMonitor.sample", "RedisMonitor.sample", "LedgerCheck.check", "ResourceRecorder.compact");
    private final ObjectProvider<ScheduledAnnotationBeanPostProcessor> scheduler;
    private final Map<String, State> states = new ConcurrentHashMap<>();

    public JobMonitor(ObjectProvider<ScheduledAnnotationBeanPostProcessor> scheduler) {
        this.scheduler = scheduler;
    }

    public record Run(Instant at, long millis, String error,int total,int succeeded,int failed) {}
    public record Job(String name, Instant next, boolean running, boolean manual, Run last, List<Run> failures) {}

    private static final class State {
        boolean running;
        Run last;
        long lastManual;
        final Deque<Run> failures = new ArrayDeque<>();

        synchronized boolean begin() {
            if (running) return false;
            running = true;
            return true;
        }

        synchronized void finish(Run result) {
            running = false;
            last = result;
            if (result.error() != null) {
                failures.addFirst(result);
                if (failures.size() > 10) failures.removeLast();
            }
        }

        synchronized void request() {
            long now = System.currentTimeMillis();
            if (running || now - lastManual < 30000) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 실행 중이거나 30초 이내에 요청한 작업입니다.");
            lastManual = now;
        }

        synchronized Job view(String name, Instant next) {
            return new Job(name, next, running, MANUAL.contains(name), last, List.copyOf(failures));
        }
    }

    @Around("@annotation(org.springframework.scheduling.annotation.Scheduled) && execution(void spring.study..*(..))")
    public Object observe(ProceedingJoinPoint call) throws Throwable {
        String name = call.getTarget().getClass().getName();
        name = name.substring(name.lastIndexOf('.') + 1) + "." + call.getSignature().getName();
        State state = states.computeIfAbsent(name, key -> new State());
        if (!state.begin()) return null;
        Instant now = Instant.now();
        long start = System.nanoTime();
        String error = null;
        BatchRun.begin();
        try {
            return call.proceed();
        } catch (Throwable failure) {
            error = failure.getClass().getSimpleName();
            throw failure;
        } finally {
            int[] count=BatchRun.finish();
            if(error==null && count[1]>0) error=count[1]==count[0]?"전체 실패":"부분 실패";
            state.finish(new Run(now, (System.nanoTime() - start) / 1_000_000, error,count[0],count[0]-count[1],count[1]));
        }
    }

    private Map<String, ScheduledTask> registered() {
        TreeMap<String, ScheduledTask> tasks = new TreeMap<>();
        ScheduledAnnotationBeanPostProcessor processor = scheduler.getIfAvailable();
        if (processor == null) return tasks;
        for (ScheduledTask task : processor.getScheduledTasks()) {
            // Spring wraps the runnable to track outcomes; the task description retains the qualified method name.
            String method = task.getTask().toString();
            if (!method.startsWith("spring.study.")) continue;
            int start = method.lastIndexOf('.', method.lastIndexOf('.') - 1);
            tasks.put(method.substring(start + 1), task);
        }
        return tasks;
    }

    public List<Job> snapshot() {
        ArrayList<Job> result = new ArrayList<>();
        registered().forEach((name, task) -> result.add(states.computeIfAbsent(name, key -> new State()).view(name, task.nextExecution())));
        return result;
    }

    public long failedCount() {
        return snapshot().stream().filter(job -> job.last() != null && job.last().error() != null).count();
    }

    public void trigger(String name) {
        if (!MANUAL.contains(name)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        ScheduledTask task = registered().get(name);
        if (task == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        states.computeIfAbsent(name, key -> new State()).request();
        task.getTask().getRunnable().run();
    }
}
