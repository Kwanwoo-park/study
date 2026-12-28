package spring.study.diary.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.service.ImageS3Service;
import spring.study.common.component.ImageFiles;
import spring.study.common.web.ApiResponses;
import spring.study.diary.dto.DiaryImageRequestDto;
import spring.study.diary.dto.DiaryListResponseDto;
import spring.study.diary.dto.DiaryRequestDto;
import spring.study.diary.dto.DiaryResponseDto;
import spring.study.diary.entity.Diary;
import spring.study.diary.entity.DiaryImage;
import spring.study.diary.service.DiaryImageService;
import spring.study.diary.service.DiaryService;
import spring.study.member.entity.Member;

import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

import static spring.study.diary.service.DiaryService.LIST_PAGE_SIZE;

@Service
@RequiredArgsConstructor
@Slf4j
public class DiaryApiFacade {
    private final DiaryService diaryService;
    private final DiaryImageService diaryImageService;
    private final ImageS3Service imageS3Service;

    public ResponseEntity<?> uploadImages(List<MultipartFile> files) {
        switch (ImageFiles.check(files)) {
            case EMPTY -> throw new IllegalArgumentException("이미지 파일이 없습니다");
            case TOO_MANY -> throw new IllegalArgumentException("이미지는 최대 10장까지 업로드할 수 있습니다");
            case UNSUPPORTED -> throw new IllegalArgumentException("JPG, JPEG, PNG, GIF 이미지만 업로드할 수 있습니다");
            case OK -> { }
        }

        List<String> uploadedUrls = new ArrayList<>();

        try {
            for (MultipartFile file : files)
                uploadedUrls.add(imageS3Service.uploadImageToS3(file));
        } catch (IOException | RuntimeException exception) {
            imageS3Service.deleteImgSrc(uploadedUrls);

            log.error("일기 이미지 업로드 실패", exception);

            return ApiResponses.status(HttpStatus.INTERNAL_SERVER_ERROR, Map.of(
                    "result", -1,
                    "message", "이미지 업로드 중 오류가 발생했습니다"
            ));
        }

        return ApiResponses.ok(Map.of(
                "result", uploadedUrls.size(),
                "imageUrls", uploadedUrls
        ));
    }

    @Transactional
    public ResponseEntity<?> create(DiaryRequestDto requestDto, Member member) {
        validate(member, requestDto, false);

        Diary diary = diaryService.create(requestDto, member);
        List<DiaryImage> images = toImages(requestDto.getImages());
        images.forEach(diary::addImage);
        diaryImageService.saveAll(images);

        return ApiResponses.ok(Map.of(
                "result", diary.getId(),
                "diary", new DiaryResponseDto(diary)
        ));
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> findById(Long id, Member member) {
        DiaryResponseDto diary = diaryService.findDetail(id, member);

        return ApiResponses.ok(Map.of(
                "result", diary.getId(),
                "diary", diary
        ));
    }

    @Transactional(readOnly = true)
    public ResponseEntity<?> list(Member member, String title, int page) {
        Page<DiaryListResponseDto> diaries = diaryService.findPage(member, title, page, LIST_PAGE_SIZE);
        return ApiResponses.ok(Map.of(
                "result", diaries.getNumberOfElements(),
                "diaries", diaries.getContent(),
                "totalCount", diaries.getTotalElements(),
                "hasNext", diaries.hasNext(),
                "nextPage", diaries.hasNext() ? diaries.getNumber() + 1 : 0
        ));
    }

    @Transactional
    public ResponseEntity<?> update(DiaryRequestDto requestDto, Member member) {
        validate(member, requestDto, true);
        Diary diary = diaryService.findByIdAndMember(requestDto.getId(), member);
        List<String> removedImageUrls = new ArrayList<>();

        diary.update(requestDto.getTitle(), requestDto.getContent());

        if (requestDto.getImages() != null) {
            Set<String> requestedImageUrls = requestDto.getImages().stream()
                    .filter(Objects::nonNull)
                    .map(DiaryImageRequestDto::getImageUrl)
                    .collect(Collectors.toSet());

            removedImageUrls = diary.getImages().stream()
                    .map(DiaryImage::getImageUrl)
                    .filter(url -> !requestedImageUrls.contains(url))
                    .toList();

            diaryImageService.deleteByDiary(diary);
            new ArrayList<>(diary.getImages()).forEach(diary::removeImage);

            List<DiaryImage> images = toImages(requestDto.getImages());
            images.forEach(diary::addImage);
            diaryImageService.saveAll(images);
        }

        DiaryResponseDto responseDto = diaryService.save(diary);

        imageS3Service.deleteImgSrc(removedImageUrls);

        return ApiResponses.ok(Map.of(
                "result", responseDto.getId(),
                "diary", responseDto
        ));
    }

    @Transactional
    public ResponseEntity<?> delete(Long id, Member member) {
        Diary diary = diaryService.findByIdAndMember(id, member);

        List<String> imageUrls = diary.getImages().stream()
                .map(DiaryImage::getImageUrl)
                .toList();

        diaryImageService.deleteByDiary(diary);
        diaryService.delete(diary);

        if (!imageUrls.isEmpty()) {
            imageS3Service.deleteImgSrc(imageUrls);
        }

        return ApiResponses.ok(Map.of(
                "result", id
        ));
    }

    private List<DiaryImage> toImages(List<DiaryImageRequestDto> images) {
        if (images == null) return List.of();

        return images.stream()
                .filter(Objects::nonNull)
                .map(DiaryImageRequestDto::toEntity)
                .toList();
    }

    private void validate(Member member, DiaryRequestDto requestDto, boolean requireId) {
        if (member == null) {
            throw new AccessDeniedException("로그인이 필요합니다");
        } else if (requestDto == null) {
            throw new IllegalArgumentException("일기 내용을 입력해 주세요");
        } else if (requireId && requestDto.getId() == null) {
            throw new IllegalArgumentException("일기 ID가 필요합니다");
        } else if (requestDto.getTitle() == null || requestDto.getTitle().isBlank()) {
            throw new IllegalArgumentException("제목을 입력해 주세요");
        } else if (requestDto.getTitle().length() > 200) {
            throw new IllegalArgumentException("제목은 200자 이하여야 합니다");
        } else if (requestDto.getContent() == null) {
            throw new IllegalArgumentException("본문을 입력해 주세요");
        }
    }
}
