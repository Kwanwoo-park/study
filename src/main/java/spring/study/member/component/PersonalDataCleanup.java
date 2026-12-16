package spring.study.member.component;

import lombok.RequiredArgsConstructor;
import spring.study.aws.service.ImageS3Service;
import spring.study.collection.entity.Collection;
import spring.study.collection.service.CollectionService;
import spring.study.diary.entity.Diary;
import spring.study.diary.entity.DiaryImage;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;
import spring.study.memo.service.MemoService;
import spring.study.todo.service.TodoService;
import java.util.List;

@org.springframework.stereotype.Component
@RequiredArgsConstructor
public class PersonalDataCleanup {
    private final CollectionService collectionService;
    private final TodoService todoService;
    private final MemoService memoService;
    private final DiaryService diaryService;
    private final DiaryImageService diaryImageService;
    private final ImageS3Service imageS3Service;

    public void removePersonalContent(Member member) {
        List<String> collectionImages = collectionService.findByMember(member).stream()
                .map(Collection::getImgSrc)
                .toList();
        imageS3Service.deleteImgSrc(collectionImages);
        collectionService.deleteByMember(member);
        removeDiaries(member);
        todoService.deleteByMember(member);
        memoService.deleteByMember(member);
    }

    public void removeDiaries(Member member) {
        for (Diary diary : member.getDiaries()) {
            imageS3Service.deleteImgSrc(diary.getImages().stream().map(DiaryImage::getImageUrl).toList());
            diaryImageService.deleteByDiary(diary);
        }
        diaryService.deleteByMember(member);
    }
}
