package spring.study.common.component;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

@Component
public class DailyQuotes {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final List<Entry> entries;

    public DailyQuotes() throws IOException {
        var resource = new ClassPathResource("quotes/daily.tsv");
        try (var input = resource.getInputStream();
             var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            entries = reader.lines().map(Entry::parse).toList();
        }
        if (entries.isEmpty()) throw new IllegalStateException("오늘의 명언 목록이 비어 있습니다.");
    }

    public DailyQuote today() {
        return at(Instant.now());
    }

    DailyQuote at(Instant instant) {
        var date = instant.atZone(SEOUL).toLocalDate();
        // The file already alternates East and West. All servers follow the same cycle.
        var entry = entries.get(Math.floorMod(date.toEpochDay(), entries.size()));
        long nextChangeAt = date.plusDays(1).atStartOfDay(SEOUL).toInstant().toEpochMilli();
        return new DailyQuote(date.toString(), nextChangeAt, entry.text(), entry.author(),
                entry.source(), entry.url(), entry.paraphrased());
    }

    public record DailyQuote(String date, long nextChangeAt, String text, String author,
                             String source, String url, boolean paraphrased) {}

    private record Entry(String author, String source, String url, boolean paraphrased, String text) {
        static Entry parse(String line) {
            String[] fields = line.split("\\t", -1);
            if (fields.length != 6 || !fields[3].startsWith("https://")) {
                throw new IllegalArgumentException("명언의 열 수 또는 출처 주소를 확인하세요.");
            }
            boolean paraphrased = switch (fields[4]) {
                case "paraphrase" -> true;
                case "aphorisms" -> false;
                default -> throw new IllegalArgumentException("알 수 없는 명언 출처 " + fields[4]);
            };
            return new Entry(fields[1], fields[2], fields[3], paraphrased, fields[5]);
        }
    }
}
