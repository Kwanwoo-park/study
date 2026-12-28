package spring.study.notification.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import spring.study.notification.entity.PushDevice;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

@Component
public class MobilePushTransport {
    private static final URI GOOGLE_TOKEN = URI.create("https://oauth2.googleapis.com/token");
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    public enum Outcome { SENT, INVALID_DEVICE, RETRY, REJECTED }

    private final ObjectMapper json;
    private final Environment environment;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private Token fcm;
    private Token apns;

    public MobilePushTransport(ObjectMapper json, Environment environment) {
        this.json = json;
        this.environment = environment;
    }

    public boolean enabled(PushDevice.Platform platform) {
        return platform == PushDevice.Platform.ANDROID ? configured("push.fcm.project-id") && configured("push.fcm.credentials-file")
                : configured("push.apns.team-id") && configured("push.apns.key-id")
                  && configured(topic(platform)) && configured("push.apns.key-file");
    }

    private static String topic(PushDevice.Platform platform) {
        return platform == PushDevice.Platform.MACOS ? "push.apns.mac-topic" : "push.apns.topic";
    }

    public Outcome send(PushDevice device, long notificationId, String title, String body)
            throws IOException, InterruptedException, GeneralSecurityException {
        return send(device, notificationId, title, body, "");
    }

    public Outcome send(PushDevice device, long notificationId, String title, String body, String category)
            throws IOException, InterruptedException, GeneralSecurityException {
        return send(device,notificationId,title,body,category,null);
    }

    public Outcome send(PushDevice device, long notificationId, String title, String body, String category, Long badge)
            throws IOException, InterruptedException, GeneralSecurityException {
        HttpRequest request = device.getPlatform() == PushDevice.Platform.ANDROID
                ? fcm(device.getToken(), notificationId, title, body, category, badge)
                : apns(device, notificationId, title, body, category, badge);
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status >= 200 && status < 300) return Outcome.SENT;
        if (status == 410 || status == 404 && response.body().contains("UNREGISTERED")) return Outcome.INVALID_DEVICE;
        if (status == 429 || status >= 500) return Outcome.RETRY;
        return Outcome.REJECTED;
    }

    private HttpRequest fcm(String device, long id, String title, String body, String category, Long badge)
            throws IOException, InterruptedException, GeneralSecurityException {
        String project = property("push.fcm.project-id");
        if (!project.matches("[a-zA-Z0-9-]+")) throw new GeneralSecurityException("Invalid Firebase project ID");
        URI uri = URI.create("https://fcm.googleapis.com/v1/projects/" + project + "/messages:send");
        if (!category.isBlank()) {
            HashMap<String, String> data = new HashMap<>(
                    Map.of("studyNotificationId", Long.toString(id), "category", category, "title", title, "body", body));
            if (badge != null) data.put("badge",badge.toString());
            Map<String, Object> message = Map.of("token", device, "data", data, "android", Map.of("priority", "HIGH",
                    "ttl", category.equals("STUDY_CALL") ? "0s" : "3600s"));
            return builder(uri, firebaseToken()).POST(HttpRequest.BodyPublishers.ofString(
                    json.writeValueAsString(Map.of("message", message)))).build();
        }
        return builder(uri, firebaseToken())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("message", Map.of(
                        "token", device, "notification", Map.of("title", title, "body", body),
                        "data", Map.of("studyNotificationId", Long.toString(id)),
                        "android", Map.of("ttl", "3600s", "notification", Map.of("tag", "study-" + id))))))).build();
    }

    private HttpRequest apns(PushDevice device, long id, String title, String body, String category, Long badge)
            throws IOException, GeneralSecurityException {
        Map<String,Object> aps = new java.util.HashMap<>(Map.of("alert", Map.of("title",title,"body",body),
                "sound","default","category",category));
        if (badge != null) aps.put("badge",badge);
        boolean mac = device.getPlatform() == PushDevice.Platform.MACOS;
        boolean call = (mac && category.equals("KW_CALL")) || category.equals("STUDY_CALL");
        String host = environment.getProperty(mac ? "push.apns.mac-sandbox" : "push.apns.sandbox", Boolean.class, false)
                ? "api.sandbox.push.apple.com" : "api.push.apple.com";
        return builder(URI.create("https://" + host + "/3/device/" + device.getToken()), appleToken())
                .version(HttpClient.Version.HTTP_2)
                .header("apns-topic", property(topic(device.getPlatform())))
                .header("apns-push-type", "alert")
                .header("apns-collapse-id", "study-" + id)
                .header("apns-expiration", call ? "0" : Long.toString(Instant.now().plus(Duration.ofHours(1)).getEpochSecond()))
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                        "aps", aps,
                        "studyNotificationId", Long.toString(id))))).build();
    }

    private HttpRequest.Builder builder(URI uri, String token) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
    }

    private synchronized String firebaseToken() throws IOException, InterruptedException, GeneralSecurityException {
        Instant now = Instant.now();
        if (fcm != null && fcm.reusable(now)) return fcm.value();
        JsonNode service = json.readTree(Files.readString(Path.of(property("push.fcm.credentials-file"))));
        String assertion = sign(Map.of("alg", "RS256", "typ", "JWT"), Map.of(
                "iss", service.path("client_email").asText(), "aud", GOOGLE_TOKEN.toString(),
                "scope", "https://www.googleapis.com/auth/firebase.messaging",
                "iat", now.getEpochSecond(), "exp", now.plusSeconds(3600).getEpochSecond()),
                privateKey(service.path("private_key").asText(), "RSA"), "SHA256withRSA");
        HttpRequest request = HttpRequest.newBuilder(GOOGLE_TOKEN).timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion="
                        + URLEncoder.encode(assertion, StandardCharsets.UTF_8))).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("Firebase token endpoint returned " + response.statusCode());
        JsonNode issued = json.readTree(response.body());
        String token = issued.path("access_token").asText();
        if (token.isBlank()) throw new IOException("Firebase token response was incomplete");
        fcm = new Token(token, now.plusSeconds(issued.path("expires_in").asLong(3600)));
        return token;
    }

    private synchronized String appleToken() throws IOException, GeneralSecurityException {
        Instant now = Instant.now();
        if (apns != null && apns.reusable(now)) return apns.value();
        String token = sign(Map.of("alg", "ES256", "kid", property("push.apns.key-id")),
                Map.of("iss", property("push.apns.team-id"), "iat", now.getEpochSecond()),
                privateKey(Files.readString(Path.of(property("push.apns.key-file"))), "EC"), "SHA256withECDSAinP1363Format");
        apns = new Token(token, now.plus(Duration.ofMinutes(55)));
        return token;
    }

    private PrivateKey privateKey(String pem, String algorithm) throws GeneralSecurityException {
        String key = pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(key)));
    }

    private String sign(Map<String, ?> header, Map<String, ?> claims, PrivateKey key, String algorithm)
            throws IOException, GeneralSecurityException {
        String content = URL_ENCODER.encodeToString(json.writeValueAsBytes(header)) + "."
                + URL_ENCODER.encodeToString(json.writeValueAsBytes(claims));
        Signature signature = Signature.getInstance(algorithm);
        signature.initSign(key);
        signature.update(content.getBytes(StandardCharsets.US_ASCII));
        return content + "." + URL_ENCODER.encodeToString(signature.sign());
    }

    private String property(String key) {
        return environment.getRequiredProperty(key).strip();
    }

    private boolean configured(String key) {
        return !environment.getProperty(key, "").isBlank();
    }

    private record Token(String value, Instant expiresAt) {
        boolean reusable(Instant now) { return expiresAt.isAfter(now.plusSeconds(90)); }
    }
}
