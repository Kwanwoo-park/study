package spring.study.forbidden.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.search.KeyboardSearch;
import spring.study.forbidden.dto.ForbiddenResponseDto;
import spring.study.forbidden.entity.Forbidden;
import spring.study.forbidden.entity.Risk;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.repository.ForbiddenRepository;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ForbiddenService {
    private final ForbiddenRepository forbiddenRepository;

    @Transactional
    public Forbidden save(Forbidden forbidden) {
        return forbiddenRepository.save(forbidden);
    }

    @Transactional(readOnly = true)
    public String checkRequestedWord(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 100 || raw.chars().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "금칙어는 1~100자로 입력해주세요");
        }
        String word = raw.strip();
        if (forbiddenRepository.existsByWord(word)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록되었거나 검토 중인 단어입니다");
        }
        return word;
    }

    @Transactional
    public Forbidden register(String word, Risk risk) {
        if (risk == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "금칙어 위험도를 선택해주세요");
        }
        Forbidden approved = Forbidden.builder().word(checkRequestedWord(word)).risk(risk).status(Status.APPROVAL).build();
        try {
            return forbiddenRepository.saveAndFlush(approved);
        } catch (DataIntegrityViolationException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록된 단어입니다", duplicate);
        }
    }

    @Transactional(readOnly = true)
    public List<Forbidden> findAll() {
        return forbiddenRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<ForbiddenResponseDto> findByWord(String word) {
        return forbiddenRepository.searchByWord(KeyboardSearch.containsPatterns(word)).stream()
                .map(ForbiddenResponseDto::new).toList();
    }

    @Transactional(readOnly = true)
    public List<ForbiddenResponseDto> findByRisk(Risk risk) {
        return forbiddenRepository.findByRisk(risk).stream().map(ForbiddenResponseDto::new).toList();
    }

    @Transactional(readOnly = true)
    public int findWordList(Status status, String content) {
        return forbiddenRepository.findByStatus(status).stream()
                .filter(word -> content.contains(word.getWord()))
                .mapToInt(word -> word.getRisk().getValue())
                .max()
                .orElse(0);
    }

    public int updateStatus(Status status, List<Long> idList) {
        return forbiddenRepository.updateStatusInIdList(status, idList);
    }
}
