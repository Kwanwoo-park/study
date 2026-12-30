package spring.study.chat.client;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.*;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api/chat/rooms/{room}/files")
@RequiredArgsConstructor
public class ChatFiles {
    private static final int CHUNK = 1024 * 1024;
    private static final long FILE_LIMIT = 100L * CHUNK;
    private static final long MEMBER_LIMIT = 1024L * CHUNK;
    private static final int MAX_PENDING = 20;
    private static final long DAY = 86_400_000L;

    private final ChatClientApiFacade client;
    private final ChatSendApiFacade sender;
    private final JwtManager auth;
    private final JdbcTemplate db;
    private final AttachmentStorage storage;

    public record Start(String id, String name, long size) {}
    public record Item(String id, String name, String kind, long size, long offset, boolean ready, long expiresAt) {}

    private static final RowMapper<Item> ROW = (row, index) -> new Item(
            row.getString("file_key"), row.getString("display_name"), row.getString("kind"),
            row.getLong("bytes_total"), row.getLong("bytes_saved"), row.getBoolean("ready"), row.getLong("expires_at"));

    static String kind(String name) {
        if (name == null || name.length() > 150 || name.startsWith(".") || !name.equals(name.strip())
                || name.contains("/") || name.contains("\\") || name.contains(":") || !name.contains(".")
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) {
            throw new IllegalArgumentException("파일 이름을 확인해 주세요.");
        }
        return switch (extension(name)) {
            case "pdf", "txt", "zip", "docx", "xlsx", "pptx" -> "FILE";
            case "mp4", "mov" -> "VIDEO";
            case "mp3", "m4a", "wav", "aac" -> "AUDIO";
            default -> throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        };
    }

    private static String extension(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    static boolean matches(String name, byte[] head) {
        String s = new String(head, StandardCharsets.ISO_8859_1);
        return switch (extension(name)) {
            case "pdf" -> s.startsWith("%PDF-");
            case "zip", "docx", "xlsx", "pptx" -> s.startsWith("PK\003\004") || s.startsWith("PK\005\006");
            case "wav" -> s.startsWith("RIFF") && s.startsWith("WAVE", 8);
            case "mp3", "aac" -> s.startsWith("ID3") || (head.length > 1 && head[0] == -1 && (head[1] & 0xe0) == 0xe0);
            case "mp4", "mov", "m4a" -> s.startsWith("ftyp", 4);
            case "txt" -> !s.contains("\0") && !s.startsWith("MZ");
            default -> false;
        };
    }

    @PostMapping
    @Transactional
    public Item start(@PathVariable String room, @RequestBody Start request) {
        Member me = auth.requireMember();
        client.require(room, me);
        String id = request.id();
        if (id == null || !UUID.fromString(id).toString().equals(id) || request.size() < 1 || request.size() > FILE_LIMIT) {
            throw new IllegalArgumentException("파일 크기와 ID를 확인해 주세요.");
        }
        String kind = kind(request.name());
        checkQuota(me, request);
        db.update("""
                insert into chat_attachment(file_key,owner_id,room_key,display_name,kind,bytes_total,bytes_saved,ready,expires_at)
                values(?,?,?,?,?,?,0,false,?) on duplicate key update file_key=file_key
                """, id, me.getId(), room, request.name(), kind, request.size(), System.currentTimeMillis() + DAY);
        Item item = owned(me, room, id);
        if (!item.name().equals(request.name()) || item.size() != request.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return item;
    }

    private void checkQuota(Member me, Start request) {
        // A resumed upload already has a row. Count its reserved bytes only once.
        long used = db.queryForObject("""
                select coalesce(sum(bytes_total),0) from chat_attachment
                where owner_id=? and file_key<>? and expires_at>?
                """, Long.class, me.getId(), request.id(), System.currentTimeMillis());
        long pending = db.queryForObject("""
                select count(*) from chat_attachment
                where owner_id=? and file_key<>? and ready=false and expires_at>?
                """, Long.class, me.getId(), request.id(), System.currentTimeMillis());
        if (pending >= MAX_PENDING) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        if (used + request.size() > MEMBER_LIMIT) throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
    }

    private Item owned(Member me, String room, String id) {
        return db.query("""
                select * from chat_attachment
                where owner_id=? and room_key=? and file_key=? and expires_at>? for update
                """, ROW, me.getId(), room, id, System.currentTimeMillis()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @Transactional(rollbackFor = IOException.class)
    public Item put(@PathVariable String room, @PathVariable String id, @RequestParam long offset,
                    HttpServletRequest input) throws IOException {
        Member me = auth.requireMember();
        client.require(room, me);
        byte[] bytes = input.getInputStream().readNBytes(CHUNK + 1);
        Item item = owned(me, room, id);
        long next = checkChunk(item, offset, bytes);
        Path file = storage.path(item.id());
        writeChunk(file, offset, bytes);

        boolean done = next == item.size();
        if (done) {
            storage.scan(file);
            announce(room, id, me, item.name());
        }
        long expiresAt = System.currentTimeMillis() + (done ? 14 : 1) * DAY;
        db.update("update chat_attachment set bytes_saved=?,ready=?,expires_at=? where file_key=?",
                next, done, expiresAt, id);
        return owned(me, room, id);
    }

    private static long checkChunk(Item item, long offset, byte[] bytes) {
        if (item.ready() || offset != item.offset()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        long next = offset + bytes.length;
        boolean incomplete = next < item.size() && bytes.length != CHUNK;
        if (bytes.length == 0 || bytes.length > CHUNK || next > item.size() || incomplete) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (offset == 0 && !matches(item.name(), Arrays.copyOf(bytes, Math.min(256, bytes.length)))) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        }
        return next;
    }

    private static void writeChunk(Path file, long offset, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        try (RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
            if (out.length() < offset) throw new IOException("Missing upload data");
            out.seek(offset);
            out.write(bytes);
            out.setLength(offset + bytes.length);
            out.getFD().sync();
        }
    }

    private void announce(String room, String id, Member me, String name) {
        if (client.messageExists(id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        ChatMessageRequestDto message = ChatMessageRequestDto.builder()
                .id(id).roomId(room).email(me.getEmail())
                .type(MessageType.TALK).message("📎 " + name).build();
        ResponseEntity<?> result = sender.messageSend(message);
        if (!result.getStatusCode().is2xxSuccessful()) throw new ResponseStatusException(result.getStatusCode());
    }

    private List<Item> readableItems(ChatRoom room, Member me, List<Item> candidates) {
        if (candidates.isEmpty()) return List.of();
        Set<String> visible = client.readableIds(room, me, candidates.stream().map(Item::id).toList());
        return candidates.stream().filter(item -> visible.contains(item.id())).toList();
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<Item> list(@PathVariable String room) {
        Member me = auth.requireMember();
        ChatRoom entity = client.require(room, me);
        List<Item> candidates = db.query("""
                select file_key, display_name, kind, bytes_total, bytes_saved, ready, expires_at
                from chat_attachment where room_key=? and ready=true and expires_at>?
                order by expires_at desc limit 100
                """, ROW, room, System.currentTimeMillis());
        return readableItems(entity, me, candidates);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> get(@PathVariable String room, @PathVariable String id,
                                      @RequestParam long offset) throws IOException {
        Member me = auth.requireMember();
        ChatRoom entity = client.require(room, me);
        List<Item> candidates = db.query("""
                select file_key, display_name, kind, bytes_total, bytes_saved, ready, expires_at
                from chat_attachment where room_key=? and file_key=? and ready=true and expires_at>?
                """, ROW, room, id, System.currentTimeMillis());
        Item item = readableItems(entity, me, candidates).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (offset < 0 || offset >= item.size()) {
            throw new ResponseStatusException(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);
        }
        byte[] bytes = new byte[(int) Math.min(item.size() - offset, CHUNK)];
        try (RandomAccessFile in = new RandomAccessFile(storage.path(item.id()).toFile(), "r")) {
            in.seek(offset);
            in.readFully(bytes);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(bytes);
    }

    @Scheduled(fixedDelay = 3_600_000)
    @Transactional(rollbackFor = IOException.class)
    public void cleanup() throws IOException {
        for (String id : db.queryForList("select file_key from chat_attachment where expires_at<? limit 500 for update",
                String.class, System.currentTimeMillis())) {
            Files.deleteIfExists(storage.path(id));
            db.update("delete from chat_attachment where file_key=?", id);
        }
    }
}
