package spring.study.collection.service;

import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import spring.study.collection.dto.CollectionRequestDto;
import spring.study.collection.dto.CollectionResponseDto;
import spring.study.collection.entity.Collection;
import spring.study.collection.repository.CollectionRepository;
import spring.study.common.search.KeyboardSearch;
import spring.study.member.entity.Member;

import java.util.List;

@RequiredArgsConstructor
@Service
public class CollectionService {
    private final CollectionRepository collectionRepository;

    @Transactional
    public Collection save(Collection collection) {
        return collectionRepository.save(collection);
    }

    @Transactional
    public Collection save(CollectionRequestDto dto) {
        return collectionRepository.save(dto.toEntity());
    }

    @Transactional(readOnly = true)
    public Slice<CollectionResponseDto> getCollections(int cursor, int limit, String query, Member member) {
        String keyword = query.strip();
        if (keyword.length() > 255) throw new IllegalArgumentException("검색어는 255자 이내로 입력해 주세요");

        PageRequest page = PageRequest.of(cursor, limit, Sort.by(Sort.Direction.DESC, "registerTime", "id"));
        Slice<Collection> collections = keyword.isEmpty()
                ? collectionRepository.findByMember(member, page)
                : collectionRepository.searchByDescription(member, KeyboardSearch.containsPatterns(keyword), page);
        return collections.map(CollectionResponseDto::new);
    }

    @Transactional(readOnly = true)
    public List<CollectionResponseDto> findAll() {
        return collectionRepository.findAll().stream().map(CollectionResponseDto::new).toList();
    }

    @Transactional(readOnly = true)
    public List<Collection> findByMember(Member member) {
        return collectionRepository.findByMember(member);
    }

    @Transactional(readOnly = true)
    public Collection findById(Long id) {
        return collectionRepository.findById(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Long countByMember(Member member) {
        return collectionRepository.countByMember(member);
    }

    @Transactional
    public void deleteById(Long id) {
        collectionRepository.deleteById(id);
    }

    @Transactional
    public void deleteByIds(List<Long> ids) {
        collectionRepository.deleteByIdIn(ids);
    }

    public void deleteByMember(Member member) {
        collectionRepository.deleteByMember(member);
    }
}
