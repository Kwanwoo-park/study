package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class AttachmentStorage {
    private final Environment env;

    public Path path(String id) {
        String root = env.getProperty("chat.files.root", System.getProperty("user.home") + "/.study/chat-files");
        return Path.of(root).resolve(UUID.fromString(id) + ".blob");
    }

    public void scan(Path file) throws IOException {
        String scanner = env.getProperty("chat.files.scanner", "");
        if (scanner.isBlank()) return;

        Process process = new ProcessBuilder(scanner, file.toAbsolutePath().toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
