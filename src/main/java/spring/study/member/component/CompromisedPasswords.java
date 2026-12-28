package spring.study.member.component;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Set;

@Component
@Slf4j
public class CompromisedPasswords {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final String mode;

    public CompromisedPasswords(@Value("${security.password.pwned-mode:best-effort}") String mode) {
        if (!Set.of("off", "best-effort", "required").contains(mode)) throw new IllegalArgumentException("Invalid pwned-mode");
        this.mode = mode;
    }

    // Only after successful email proof. Login never queries a third party.
    public void check(String candidate) {
        if (mode.equals("off")) return;
        try {
            // SHA-1 is the range API's lookup format only. Password storage remains BCrypt.
            byte[] bytes = MessageDigest.getInstance("SHA-1").digest(candidate.getBytes(StandardCharsets.UTF_8));
            String hash = HexFormat.of().withUpperCase().formatHex(bytes);
            if (listed(range(hash.substring(0, 5)), hash.substring(5)))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "유출 이력이 있는 비밀번호입니다. 이메일을 다시 인증하고 다른 비밀번호를 선택해 주세요.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException failure) {
            if (mode.equals("required")) throw unavailable();
            log.warn("Password range service unavailable. Local policy remains active.");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    String range(String prefix) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.pwnedpasswords.com/range/" + prefix))
                .header("Add-Padding", "true").header("User-Agent", "Study-Password-Check")
                .timeout(Duration.ofSeconds(3)).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.US_ASCII));
        if (response.statusCode() != 200) throw new IOException();
        return response.body();
    }

    static boolean listed(String response, String suffix) throws IOException {
        if (response.isBlank() || response.length() > 256 * 1024) throw new IOException();
        for (String line : response.lines().toList()) {
            if (!line.matches("[0-9a-fA-F]{35}:[0-9]{1,12}")) throw new IOException();
            if (suffix.equalsIgnoreCase(line.substring(0, 35)) && Long.parseLong(line.substring(36)) > 0) return true;
        }
        return false;
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "유출 비밀번호 확인을 완료하지 못했습니다. 잠시 후 다시 인증해 주세요.");
    }
}
