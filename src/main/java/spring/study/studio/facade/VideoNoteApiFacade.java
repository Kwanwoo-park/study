package spring.study.studio.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoRequestDto;
import spring.study.memo.dto.MemoResponseDto;
import spring.study.memo.entity.MemoColor;
import spring.study.memo.service.MemoService;
import spring.study.studio.video.VideoNotes;
import spring.study.studio.video.VideoReference;
import spring.study.todo.service.TodoService;

import static spring.study.common.web.RequestChecks.text;

@Service
@RequiredArgsConstructor
public class VideoNoteApiFacade {
    private final VideoNotes notes;
    private final MemoService memos;
    private final TodoService todos;

    @Transactional
    public void add(Member me, int id, VideoNotes.Edit edit) {
        String body = text(edit.body(), edit.task() ? 255 : 8000);
        VideoReference source = notes.videoAt(id, edit.at());
        if (edit.task()) {
            todos.create(body, null, me, source.url());
            return;
        }
        MemoResponseDto note = memos.create(new MemoRequestDto(source.title(),
                body + "\n\n" + source.shareText(), MemoColor.MINT, false, null), me);
        notes.link(me, note.id(), id, edit.at());
    }
}
