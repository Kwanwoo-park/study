package spring.study.playground.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.WRITE;

/** One atomic file for both players until the DB transaction commits. */
@Component
@Slf4j
public class RooftopJournal {
    private final Path directory;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    public RooftopJournal(Environment env) {
        this(Path.of(env.getProperty("study.rooftop.journal",
                Path.of(System.getProperty("user.home"), ".study", "rooftop-results").toString())));
    }

    RooftopJournal(Path directory) {
        this.directory = directory;
    }

    List<List<RooftopRoom.Outcome>> recover() {
        ArrayList<List<RooftopRoom.Outcome>> pending = new ArrayList<>();
        if (Files.notExists(directory)) return pending;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : files) {
                try {
                    List<RooftopRoom.Outcome> match = List.of(json.readValue(file.toFile(), RooftopRoom.Outcome[].class));
                    if (match.isEmpty() || match.size() > 2 || match.stream().anyMatch(o -> !file.equals(path(o.id())))) {
                        throw new IOException("Unexpected match identifiers");
                    }
                    pending.add(match);
                } catch (IOException | IllegalArgumentException | NullPointerException invalid) {
                    log.error("옥상 경기 기록을 복구하지 못했습니다. 원본을 유지합니다. {}", file.getFileName());
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("옥상 경기 저장 경로를 읽지 못했습니다.", error);
        }
        pending.sort(Comparator.comparingLong(sides -> sides.get(0).playedAt()));
        return pending;
    }

    void save(List<RooftopRoom.Outcome> match) throws IOException {
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "match-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, WRITE)) {
                ByteBuffer bytes = ByteBuffer.wrap(json.writeValueAsBytes(match));
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(temp, path(match.get(0).id()), ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void remove(String id) throws IOException {
        Files.deleteIfExists(path(id));
    }

    private Path path(String id) {
        return directory.resolve(UUID.fromString(id) + ".json");
    }
}
