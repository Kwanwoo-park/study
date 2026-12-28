package spring.study.collection.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.service.ImageS3Service;
import spring.study.collection.dto.CollectionRequestDto;
import spring.study.collection.dto.CollectionResponseDto;
import spring.study.collection.entity.Collection;
import spring.study.collection.service.CollectionService;
import spring.study.common.component.ImageFiles;
import spring.study.member.entity.Member;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class CollectionApiFacade {
    private final CollectionService collectionService;
    private final ImageS3Service imageS3Service;

    public ResponseEntity<?> check(Member member) {
        return ResponseEntity.ok(Map.of("result", member.getId()));
    }

    public ResponseEntity<?> load(int cursor, int limit, String query, Member member) {
        Slice<CollectionResponseDto> collections = collectionService.getCollections(cursor, limit, query, member);

        return ResponseEntity.ok(Map.of(
                "collection", collections.getContent(),
                "nextCursor", collections.hasNext() ? cursor + 2 : 0,
                "result", 10L
        ));
    }

    public ResponseEntity<?> save(CollectionRequestDto dto, Member member) {
        dto.setMember(member);
        Collection saved = collectionService.save(dto);

        return ResponseEntity.ok(Map.of(
                "result", saved.getId()
        ));
    }

    public ResponseEntity<?> saveImage(MultipartFile file) {
        if (!ImageFiles.supported(file)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "result", -10L,
                    "message", "지원하지 않는 파일 포맷입니다"
            ));
        }

        try {
            String imageUrl = imageS3Service.uploadImageToS3(file);

            return ResponseEntity.ok(Map.of(
                    "result", 10,
                    "imgSrc", imageUrl
            ));
        } catch (Exception e) {
            log.error("profile image change failed", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "result", -10L,
                    "message", "이미지 업로드 중 오류가 발생하였습니다"
            ));
        }
    }

    @Transactional
    public ResponseEntity<?> delete(List<Long> idList, Member member) {
        List<String> imgSrcList = new ArrayList<>();

        for (Long id : idList) {
            Collection collection = collectionService.findById(id);

            if (!collection.getMember().getId().equals(member.getId())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                        "result", -1,
                        "message", "본인만 지울 수 있습니다"
                ));
            }

            imgSrcList.add(collection.getImgSrc());
        }

        collectionService.deleteByIds(idList);
        imageS3Service.deleteImgSrc(imgSrcList);

        return ResponseEntity.ok(Map.of(
                "result", 1L
        ));
    }
}
