package spring.study.board.component;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import spring.study.account.service.AccountService;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardImgService;
import spring.study.board.service.BoardService;
import spring.study.common.component.ImageFiles;
import spring.study.common.component.TransactionRunner;
import spring.study.member.entity.Member;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class BoardPublisher {
    private final BoardService boardService;
    private final BoardImgService boardImgService;
    private final ImageS3Service storage;
    private final TransactionRunner transactions;
    private final AccountService accounts;

    public static String attachmentError(List<MultipartFile> files) {
        return switch (ImageFiles.checkPost(files)) {
            case EMPTY -> "사진이나 동영상을 한 개 이상 첨부해 주세요.";
            case TOO_MANY -> "사진과 동영상은 한 번에 최대 10개까지 첨부할 수 있습니다.";
            case UNSUPPORTED -> "파일당 100MB 이하의 JPG, JPEG, PNG, GIF 사진이나 MP4, MOV 동영상을 첨부해 주세요.";
            case OK -> null;
        };
    }

    public Long publish(BoardRequestDto dto, List<MultipartFile> files, Member member) throws IOException {
        List<String> keys = new ArrayList<>(files.size());
        try {
            List<BoardImg> attachments = upload(files, dto.getPrice() > 0, keys);
            return transactions.write(() -> {
                if (dto.getPrice() > 0) accounts.requirePayoutAccount(member, dto.getPayoutAccount());
                dto.setMember(member);
                Board saved = boardService.save(dto);
                attach(saved, attachments);
                return saved.getId();
            });
        } catch (IOException | RuntimeException failure) {
            discardUploads(keys, failure);
            if (failure instanceof DataIntegrityViolationException && dto.getPublishId() != null) {
                Long winner = boardService.publishedId(member, dto.getPublishId());
                if (winner != null) return winner;
            }
            throw failure;
        }
    }

    public void addMedia(Board board, List<MultipartFile> files) throws IOException {
        List<String> keys = new ArrayList<>(files.size());
        try {
            attach(board, upload(files, board.isPaid(), keys));
        } catch (IOException | RuntimeException failure) {
            discardUploads(keys, failure);
            throw failure;
        }
    }

    private List<BoardImg> upload(List<MultipartFile> files, boolean paid, List<String> keys) throws IOException {
        List<BoardImg> attachments = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            if (ImageFiles.isVideo(file)) {
                String key = BoardImg.videoObjectKey(file.getOriginalFilename(), file.getSize());
                keys.add(key);
                attachments.add(storage.uploadVideo(file, key));
                continue;
            }
            String key = paid ? BoardImg.paidObjectKey(file.getOriginalFilename(), file.getSize() > ImageFiles.MEMORY_LIMIT)
                    : "board-" + UUID.randomUUID() + "." + StringUtils.getFilenameExtension(file.getOriginalFilename());
            // A failed upload can still have created the object.
            keys.add(key);
            attachments.add(paid ? storage.uploadPaidPhoto(file, key)
                    : BoardImg.builder().imgSrc(storage.uploadImageToS3(file, key)).build());
        }
        return attachments;
    }

    private void attach(Board board, List<BoardImg> attachments) {
        attachments.forEach(item -> item.setBoard(board));
        boardImgService.saveAll(attachments);
    }

    private void discardUploads(List<String> keys, Exception failure) {
        for (String key : keys) {
            try {
                storage.deleteImage(key);
            } catch (RuntimeException cleanupFailure) {
                if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
            }
        }
    }
}
