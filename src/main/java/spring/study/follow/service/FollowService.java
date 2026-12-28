package spring.study.follow.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.follow.dto.FollowRequestDto;
import spring.study.follow.entity.Follow;
import spring.study.follow.repository.FollowRepository;
import spring.study.member.entity.Member;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RequiredArgsConstructor
@Service
public class FollowService {
    private final FollowRepository followRepository;

    @Transactional
    public Long save(FollowRequestDto followRequestDto) {
        return followRepository.save(followRequestDto.toEntity()).getId();
    }

    @Transactional
    public Follow save(Follow follow) {
        return followRepository.save(follow);
    }

    @Transactional
    public Follow save(Member member, Member target) {
        Follow follow = Follow.builder()
                .follower(member)
                .following(target)
                .build();

        return followRepository.save(follow);
    }

    @Transactional(readOnly = true)
    public Follow findFollow(Member follower, Member following) {
        return followRepository.findByFollowerAndFollowing(follower, following);
    }

    @Transactional(readOnly = true)
    public Boolean existFollow(Member follower, Member following) {
        return followRepository.existsByFollowerAndFollowing(follower, following);
    }

    /** The client looks up each flag by follow or favorite row ID. */
    @Transactional(readOnly = true)
    public Map<Long, Boolean> followingByRow(Member viewer, Map<Long, Long> profileIds) {
        if (profileIds.isEmpty()) return Map.of();
        Set<Long> followed = followRepository.findFollowedIds(viewer, profileIds.values());
        HashMap<Long, Boolean> flags = new HashMap<>();
        profileIds.forEach((rowId, profileId) -> flags.put(rowId, followed.contains(profileId)));
        return flags;
    }

    @Transactional(readOnly = true)
    public List<Follow> getVisibleFollowers(Member target, Member viewer, int cursor, int limit) {
        return followRepository.findVisibleFollowers(
                target, viewer, PageRequest.of(cursor, limit, Sort.by("id").descending())
        );
    }

    @Transactional(readOnly = true)
    public List<Follow> getVisibleFollowing(Member target, Member viewer, int cursor, int limit) {
        return followRepository.findVisibleFollowing(
                target, viewer, PageRequest.of(cursor, limit, Sort.by("id").descending())
        );
    }

    @Transactional(readOnly = true)
    public long countVisibleFollowers(Member target, Member viewer) {
        return followRepository.countVisibleFollowers(target, viewer);
    }

    @Transactional(readOnly = true)
    public long countVisibleFollowing(Member target, Member viewer) {
        return followRepository.countVisibleFollowing(target, viewer);
    }

    @Transactional(readOnly = true)
    public long countFollowers(Member member) {
        return followRepository.countByFollowing(member);
    }

    @Transactional(readOnly = true)
    public long countFollowing(Member member) {
        return followRepository.countByFollower(member);
    }

    @Transactional
    public void delete(Member follower, Member following) {
        followRepository.deleteByFollowerAndFollowing(follower, following);
    }

    @Transactional
    public void delete(Follow follow) {
        followRepository.deleteById(follow.getId());
    }

    public void deleteByFollower(Member follower) {
        followRepository.deleteByFollower(follower);
    }

    public void deleteByFollowing(Member following) {
        followRepository.deleteByFollowing(following);
    }

    @Transactional(readOnly = true)
    public List<Follow> findAll() {
        return followRepository.findAll();
    }
}
