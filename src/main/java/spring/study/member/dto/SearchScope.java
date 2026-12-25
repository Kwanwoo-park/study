package spring.study.member.dto;

import java.util.concurrent.atomic.LongAdder;

/** Per-process counters. Never retain search terms, results or account identifiers. */
public enum SearchScope {
    ALL("전체"), BOARD("게시글"), MEMBER("회원"), SAVED("저장한 글"), CHAT("대화"),
    TODO("할 일"), MEMO("메모"), DIARY("일기"), VIDEO("영상");

    private final String label;

    SearchScope(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public int maxLength() {
        return this == BOARD || this == SAVED || this == MEMBER ? 255 : 120;
    }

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
