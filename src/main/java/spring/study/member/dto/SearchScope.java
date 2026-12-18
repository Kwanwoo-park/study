package spring.study.member.dto;

import java.util.concurrent.atomic.LongAdder;

/** Per-process counters. Never retain search terms, results or account identifiers. */
public enum SearchScope {
    ALL, SAVED, TODO, MEMO, BOARD, CHAT, DIARY, MEMBER, VIDEO;

    private final LongAdder calls=new LongAdder();
    private final LongAdder nanos=new LongAdder();

    public record Timing(String scope,long calls,double averageMs) {}

    public Timing timing() {
        long count=calls.sum();
        return new Timing(name(),count,count==0?0:nanos.sum()/1000000.0/count);
    }

    public void collect(SearchScope section,Runnable request) {
        if (this!=ALL && this!=section) return;
        long start=System.nanoTime();
        try { request.run(); }
        finally {
            section.nanos.add(System.nanoTime()-start);
            section.calls.increment();
        }
    }
}
