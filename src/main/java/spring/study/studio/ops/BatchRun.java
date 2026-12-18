package spring.study.studio.ops;

import java.util.List;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;

/** Bound only for the duration of the scheduler advice. Also usable in isolated tests. */
@Slf4j
public final class BatchRun {
    private BatchRun() {}
    private static final ThreadLocal<int[]> counts=new ThreadLocal<>();

    static void begin() { counts.set(new int[2]); }
    static int[] finish() {
        int[] result=counts.get();
        counts.remove();
        return result;
    }

    public static <T> void process(List<T> ids,Consumer<T> action) {
        int[] counter=counts.get();
        for (var id:ids) {
            if (counter!=null) counter[0]++;
            try { action.accept(id); }
            catch (RuntimeException failure) {
                if (counter!=null) counter[1]++;
                log.warn("예약 항목 처리 보류 id={} type={}",id,failure.getClass().getSimpleName());
            }
        }
    }
}
