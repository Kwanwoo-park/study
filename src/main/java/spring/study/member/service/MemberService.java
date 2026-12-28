package spring.study.member.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.dto.EntityIdProjection;
import spring.study.common.dto.PageView;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.search.KeyboardSearch;
import spring.study.member.dto.AdminRoleRemoved;
import spring.study.member.dto.MemberChangedEvent;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.dto.MemberResponseDto;
import spring.study.member.dto.MemberSearchResponseDto;
import spring.study.member.dto.SearchScope;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class MemberService implements UserDetailsService {
    private final MemberRepository memberRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public boolean updatePushPreview(Long memberId, boolean enabled) {
        Member member = findByIdForUpdate(memberId).orElseThrow();
        member.setPushPreview(enabled);
        eventPublisher.publishEvent(new MemberChangedEvent(memberId));
        return enabled;
    }

    @Transactional
    public Long save(MemberRequestDto memberSaveDto) {
        return save(memberSaveDto.toEntity()).getId();
    }

    @Transactional
    public Member save(Member member) {
        boolean created = member.getId() == null;
        Member saved = memberRepository.save(member);
        if (created) eventPublisher.publishEvent(spring.study.activity.Activity.personal(
                spring.study.activity.Activity.Kind.SIGNUP, saved.getId()));
        return saved;
    }

    @Transactional(readOnly = true)
    public PageView<MemberResponseDto> findAll(Integer page, Integer size) {
        Page<Member> list = memberRepository.findAll(PageRequest.of(page, size, Sort.by("id").ascending()));
        return PageView.of(list.map(MemberResponseDto::new));
    }

    @Transactional(readOnly = true)
    public Member findById(Long id) {
        return memberRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "존재하지 않는 회원입니다"));
    }

    @Transactional(readOnly = true)
    public Slice<MemberSearchResponseDto> findMembersByName(Member viewer, String name, Long beforeId) {
        if (beforeId != null && beforeId <= 0) throw new IllegalArgumentException("올바른 회원 검색 위치를 입력해 주세요.");
        if (name != null && name.length() > SearchScope.MEMBER.maxLength()) {
            throw new IllegalArgumentException("검색어는 " + SearchScope.MEMBER.maxLength() + "자 이내로 입력해 주세요.");
        }
        if (viewer == null || name == null || name.isBlank()) return new SliceImpl<>(List.of());
        return memberRepository.searchVisibleByName(viewer, KeyboardSearch.containsPatterns(name.strip()),
                beforeId, PageRequest.of(0, 20));
    }

    @Transactional(readOnly = true)
    public List<Member> findMember(List<Long> list) {
        return memberRepository.findByIdIn(list);
    }

    @Transactional(readOnly = true)
    public Member findMember(String email) {
        return memberRepository.findByEmail(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "존재하지 않는 회원입니다"));
    }

    @Transactional(readOnly = true)
    public Member findMemberOrNull(String email) {
        return memberRepository.findByEmail(email).orElse(null);
    }

    public Member lockMemberByEmail(String email) {
        return memberRepository.findByEmailForUpdate(email).orElse(null);
    }

    public Optional<Member> findByIdForUpdate(Long id) {
        return memberRepository.findByIdForUpdate(id);
    }

    @Transactional(readOnly = true)
    public Member findMember(String phone, String birth) {
        return memberRepository.findByPhoneAndBirth(phone, birth);
    }

    @Transactional(readOnly = true)
    public Member findAdministrator() {
        return memberRepository.findByRole(Role.ADMIN);
    }

    @Transactional(readOnly = true)
    public List<Member> findAdministrators() {
        return memberRepository.findAllByRole(Role.ADMIN);
    }

    @Transactional(readOnly = true)
    public Boolean existEmail(String email) {
        return memberRepository.existsByEmail(email);
    }

    @Transactional(readOnly = true)
    public Page<Member> findNewUser(LocalDateTime start, LocalDateTime end, Pageable pageable) {
        return memberRepository.findByRegisterTimeBetweenOrderByRegisterTimeDescIdDesc(start, end, pageable);
    }

    @Transactional(readOnly = true)
    public Map<String, Member> findByEmailIn(Set<String> emailList) {
        return memberRepository.findByEmailIn(emailList).stream().collect(Collectors.toMap(Member::getEmail, Function.identity()));
    }

    @Transactional(readOnly = true)
    public List<Long> findInactiveMemberIds(List<Long> memberIds, LocalDateTime cutoff) {
        if (memberIds == null || memberIds.isEmpty()) return List.of();

        return memberRepository.findByIdInAndLastLoginTimeIsNullOrIdInAndLastLoginTimeLessThanEqual(memberIds, memberIds, cutoff)
                .stream().map(EntityIdProjection::id).toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, Member> findAllById(List<Long> members) {
        return memberRepository.findAllById(members).stream().collect(Collectors.toMap(Member::getId, Function.identity()));
    }

    @Transactional
    public void deleteById(Long id) {
        memberRepository.deleteById(id);
        eventPublisher.publishEvent(new spring.study.member.dto.MemberDeletedEvent(id));
    }

    @Transactional
    public void activate(Long id) {
        memberRepository.findById(id).orElseThrow().activate();

        publishMemberChanged(id);
    }

    @Transactional
    public void ban(Long id) {
        memberRepository.findById(id).orElseThrow().ban();

        publishMemberChanged(id);
    }

    @Transactional
    public void updateProfile(Long id, String profile) {
        Member member = memberRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 회원입니다."
        ));

        member.changeProfile(profile);
        publishMemberChanged(id);
    }

    @Transactional
    public Member updateLastLoginTime(Long id) {
        Member member = memberRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 회원입니다."
        ));

        member.changeLastLoginTime(LocalDateTime.now());
        eventPublisher.publishEvent(spring.study.activity.Activity.personal(spring.study.activity.Activity.Kind.LOGIN, id));
        publishMemberChanged(id);

        return member;
    }

    @Transactional
    public int updatePhoneAndBirth(Long id, String phone, String birth) {
        Member member = memberRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 회원입니다."
        ));

        if (memberRepository.existsByPhone(phone))
            return -2;

        String regEx = "(\\d{3})(\\d{3,4})(\\d{4})";
        phone = phone.replaceAll("-", "");
        phone = phone.replaceAll(regEx, "$1-$2-$3");

        member.changePhoneAndBirth(phone, birth);
        publishMemberChanged(id);

        return member.getId().intValue();
    }

    @Transactional
    public int updateRole(Long id, Role role) {
        Member member = findByIdForUpdate(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 회원입니다."
        ));

        if (member.getRole() == Role.ADMIN && role != Role.ADMIN)
            eventPublisher.publishEvent(new AdminRoleRemoved(id));
        member.changeRole(role);
        publishMemberChanged(id);

        return member.getId().intValue();
    }

    @Transactional
    public long updateVisibility(Long id, CommonVisibility visibility) {
        Member member = memberRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 회원입니다."
        ));

        member.changeVisibility(visibility);
        publishMemberChanged(id);

        return member.getId();
    }

    @Transactional
    public void updateAudioCallEnabled(Long id, boolean audioCallEnabled) {
        Member member = memberRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 회원입니다."
        ));

        member.changeAudioCallEnabled(audioCallEnabled);
        publishMemberChanged(id);

    }

    private void publishMemberChanged(Long memberId) {
        eventPublisher.publishEvent(new MemberChangedEvent(memberId));
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new BadCredentialsException("이메일이나 비밀번호를 확인해주세요"));
    }
}
