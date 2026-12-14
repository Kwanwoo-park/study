package spring.study.common.component;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import spring.study.member.dto.MobileCapabilities;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;

class DailyQuotesTest {
    private final DailyQuotes quotes = new DailyQuotes();

    DailyQuotesTest() throws IOException {}

    @Test
    void changesAtSeoulMidnightEvenOnLeapDay() throws IOException {
        Instant midnight = Instant.parse("2028-02-28T15:00:00Z");
        var before = quotes.at(midnight.minusNanos(1));
        var after = quotes.at(midnight);
        assertThat(before.date()).isEqualTo("2028-02-28");
        assertThat(before.nextChangeAt()).isEqualTo(midnight.toEpochMilli());
        assertThat(after.date()).isEqualTo("2028-02-29");
        assertThat(after.text()).isNotEqualTo(before.text());
        assertThat(new DailyQuotes().at(midnight.plusSeconds(86399))).isEqualTo(after);
        assertThat(MobileCapabilities.CURRENT.features()).contains("dailyQuote");
    }

    @Test
    void fullCycleHasDistinctSourcedQuotesAlternatingEastAndWest() throws IOException {
        var rows = new ClassPathResource("quotes/daily.tsv").getContentAsString(StandardCharsets.UTF_8).lines().toList();
        assertThat(rows).hasSize(1000);
        var texts = new HashSet<String>();
        for (int day = 0; day < rows.size(); day++) {
            var quote = quotes.at(Instant.EPOCH.plus(day, ChronoUnit.DAYS));
            assertThat(rows.get(day)).startsWith(day % 2 == 0 ? "E\t" : "W\t");
            assertThat(quote.author()).isNotBlank();
            assertThat(quote.source()).isNotBlank();
            assertThat(quote.text()).isNotBlank();
            assertThat(URI.create(quote.url()).getHost()).isIn("github.com", "www.gutenberg.org", "en.wikisource.org");
            if (!quote.paraphrased()) assertThat(quote.url()).startsWith("https://github.com/jjh2613/aphorisms/");
            assertThat(texts.add(quote.text())).as(quote.text()).isTrue();
        }
        assertThat(quotes.at(Instant.EPOCH.plus(1000, ChronoUnit.DAYS)).text()).isEqualTo(quotes.at(Instant.EPOCH).text());
    }
}
