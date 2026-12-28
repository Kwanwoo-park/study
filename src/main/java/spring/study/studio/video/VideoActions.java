package spring.study.studio.video;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.member.entity.Member;
import spring.study.studio.facade.VideoNoteApiFacade;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/studio")
@RequiredArgsConstructor
public class VideoActions {
    private final VideoLibrary videos;
    private final VideoCatalog catalog;
    private final ChatSendApiFacade chat;
    private final VideoNotes notes;
    private final VideoNoteApiFacade videoNotes;

    @PostMapping("/videos/{id}/notes")
    public void add(@AuthenticationPrincipal Member me,@PathVariable int id,@RequestBody VideoNotes.Edit edit) {
        videoNotes.add(me, id, edit);
    }

    @GetMapping("/video-notes")
    public List<VideoNotes.Link> links(@AuthenticationPrincipal Member me) { return notes.links(me); }

    public record Comment(int at, String body) {}
    public record ListEdit(Long id, String title, List<Integer> tracks) {}
    public record Share(String room, int at, UUID messageId) {}

    @GetMapping("/videos")
    public List<VideoCatalog.Card> catalog(@AuthenticationPrincipal Member me, @RequestParam(defaultValue = "latest") String mode, @RequestParam(defaultValue = "") String query, @RequestParam(defaultValue = "") String category, @RequestParam(defaultValue = "0") int page, @RequestParam(required = false) List<Integer> ids) {
        return catalog.list(me, mode, query, category, page, ids == null ? List.of() : ids);
    }

    @GetMapping("/videos/categories")
    public List<String> categories() { return catalog.categories(); }

    @PutMapping("/videos/{id}/progress")
    public void progress(@AuthenticationPrincipal Member me, @PathVariable int id, @RequestBody VideoLibrary.Progress body) {
        videos.progress(me, id, body);
    }

    @DeleteMapping("/videos/history")
    public void forget(@AuthenticationPrincipal Member me, @RequestParam(required = false) Integer id) { videos.forget(me, id); }

    @PutMapping("/videos/{id}/like")
    public void like(@AuthenticationPrincipal Member me, @PathVariable int id, @RequestParam boolean liked) {
        videos.like(me, id, liked);
    }

    @GetMapping("/videos/{id}/comments")
    public List<VideoLibrary.Comment> comments(@AuthenticationPrincipal Member me, @PathVariable int id, @RequestParam(defaultValue = "0") int page) {
        return videos.comments(me, id, page);
    }

    @PostMapping("/videos/{id}/comments")
    public void comment(@AuthenticationPrincipal Member me, @PathVariable int id, @RequestBody Comment body) {
        videos.comment(me, id, body.at, body.body);
    }

    @DeleteMapping("/comments/{id}")
    public void remove(@AuthenticationPrincipal Member me, @PathVariable long id) { videos.deleteComment(me, id); }

    @PostMapping("/videos/{id}/share")
    public ResponseEntity<?> share(@AuthenticationPrincipal Member me, @PathVariable int id, @RequestBody Share request) {
        ChatMessageRequestDto dto = ChatMessageRequestDto.builder().roomId(request.room).type(MessageType.TALK).email(me.getEmail())
                .message(videos.shareText(id, request.at)).id(Objects.requireNonNullElseGet(request.messageId, UUID::randomUUID).toString()).build();
        return chat.messageSend(dto);
    }

    @GetMapping("/playlists")
    public List<VideoLibrary.Playlist> lists(@AuthenticationPrincipal Member me) { return videos.playlists(me); }

    @PostMapping("/playlists")
    public VideoLibrary.Playlist save(@AuthenticationPrincipal Member me, @RequestBody ListEdit edit) {
        return videos.playlist(me, edit.id, edit.title, edit.tracks);
    }

    @DeleteMapping("/playlists/{id}")
    public void removeList(@AuthenticationPrincipal Member me, @PathVariable long id) { videos.deleteList(me, id); }

    @GetMapping("/admin/video-stats")
    public List<VideoCatalog.Analytics> stats(@RequestParam(defaultValue = "0") int page) { return catalog.analytics(page); }
}
