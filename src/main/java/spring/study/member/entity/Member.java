package spring.study.member.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import spring.study.account.entity.Account;
import spring.study.common.entity.BasetimeEntity;
import spring.study.common.entity.CommonVisibility;
import spring.study.collection.entity.Collection;
import spring.study.board.entity.Board;
import spring.study.reply.entity.Reply;
import spring.study.favorite.entity.Favorite;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.comment.entity.Comment;
import spring.study.diary.entity.Diary;
import spring.study.follow.entity.Follow;
import spring.study.notification.entity.Notification;

import java.io.Serial;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Setter
@DynamicUpdate
@Entity(name = "member")
public class Member extends BasetimeEntity implements UserDetails {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final String LEGACY_DEFAULT_PROFILE = "KakaoTalk_Photo_2023-04-14-21-36-15.jpeg";
    public static final String DEFAULT_PROFILE = "/img/" + LEGACY_DEFAULT_PROFILE;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "member_id")
    private Long id;

    @NotNull
    @Column(unique = true)
    private String email;

    @NotNull
    @JsonIgnore
    private String pwd;

    @NotNull
    private String name;

    @NotNull
    private Role role;

    @Convert(converter = MemberStatusConverter.class)
    @Column(nullable = false)
    private MemberStatus accountStatus = MemberStatus.ACTIVE;

    private LocalDateTime suspendedUntil;

    @Column(nullable = false)
    private int warningCount;

    @NotNull
    @Column(unique = true)
    private String phone;

    @NotNull
    private String birth;

    @NotNull
    private String profile;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(
            name = "visibility",
            nullable = false,
            length = 20,
            columnDefinition = "varchar(20) default 'PUBLIC'"
    )
    private CommonVisibility visibility = CommonVisibility.PUBLIC;

    @Column(
            name = "audio_call_enabled",
            nullable = false,
            columnDefinition = "boolean default true"
    )
    private boolean audioCallEnabled = true;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean pushPreview;

    @JsonIgnore
    @Setter(AccessLevel.NONE)
    @Column(name = "support_account", length = 32)
    private String supportAccount;

    public boolean acceptsSupport() {
        return supportAccount != null && !isAccessBlocked();
    }

    public void receiveSupportIn(String account) {
        this.supportAccount = account;
    }

    @Column(name = "last_login_time")
    private LocalDateTime lastLoginTime;

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Board> board = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Favorite> favorites = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Comment> comment = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Reply> reply = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "follower")
    private List<Follow> follower = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "following")
    private List<Follow> following = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<ChatRoomMember> chatRoomMembers= new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<ChatMessage> messages = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Notification> notifications = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Collection> collections = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Account> accountList = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "member")
    private List<Diary> diaries = new ArrayList<>();

    @Builder
    public Member(Long id, String email, String pwd, String name, Role role, LocalDateTime lastLoginTime, String profile, String phone, String birth, MemberStatus accountStatus, LocalDateTime suspendedUntil, int warningCount, CommonVisibility visibility, Boolean audioCallEnabled) {
        this.id = id;
        this.email = email;
        this.pwd = pwd;
        this.name = name;
        this.role = role;
        this.lastLoginTime = lastLoginTime;
        this.profile = profile;
        this.phone = phone;
        this.birth = birth;
        this.accountStatus = accountStatus == null ? MemberStatus.ACTIVE : accountStatus;
        this.suspendedUntil = suspendedUntil;
        this.warningCount = warningCount;
        this.visibility = visibility == null ? CommonVisibility.PUBLIC : visibility;
        this.audioCallEnabled = audioCallEnabled == null || audioCallEnabled;
    }

    public String getProfile() {
        return normalizeProfile(profile);
    }

    public static String normalizeProfile(String profile) {
        return LEGACY_DEFAULT_PROFILE.equals(profile) ? DEFAULT_PROFILE : profile;
    }

    @Transient
    @JsonIgnore
    @JsonDeserialize(as = SimpleGrantedAuthority.class)
    private Set<SimpleGrantedAuthority> authorities;

    @Override
    public java.util.Collection<? extends GrantedAuthority> getAuthorities() {
        Set<GrantedAuthority> roles = new HashSet<>();
        roles.add(new SimpleGrantedAuthority(role.getValue()));
        return roles;
    }

    @Override
    @JsonIgnore
    public String getPassword() {
        return this.pwd;
    }

    @Override
    public String getUsername() {
        return this.email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return !isAccessBlocked();
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return !isAccessBlocked();
    }

    public String displayName() {
        if (name == null || name.isBlank()) return email;
        return name;
    }

    public boolean isAccessBlocked() {
        if (role == Role.DENIED || accountStatus == MemberStatus.BANNED) return true;
        return accountStatus == MemberStatus.SUSPENDED
                && suspendedUntil != null
                && suspendedUntil.isAfter(LocalDateTime.now());
    }

    public void addWarning() {
        warningCount++;
    }

    public void suspendUntil(LocalDateTime until) {
        accountStatus = MemberStatus.SUSPENDED;
        suspendedUntil = until;
    }

    public void ban() {
        accountStatus = MemberStatus.BANNED;
        suspendedUntil = null;
        role = Role.DENIED;
    }

    public void activate() {
        accountStatus = MemberStatus.ACTIVE;
        suspendedUntil = null;
        if (role == Role.DENIED) role = Role.USER;
    }

    public void removeComment(Comment cmt) {
        for (Comment c : comment) {
            if (c.getId().equals(cmt.getId())) {
                comment.remove(c);
                break;
            }
        }
    }

    public void addFollower(Follow follower) {
        follower.addFollower(this);
    }

    public void addFollowing(Follow following) {
        following.addFollowing(this);
    }

    public void removeFollower(Follow follow) {
        for (Follow f : follower) {
            if (f.getFollowing().email.equals(follow.getFollowing().email)) {
                follower.remove(f);
                break;
            }
        }
    }

    public void addMessage(ChatMessage message) {
        message.addMember(this);
    }

    public void addChatRoomMembers(ChatRoomMember chatRoomMember) {
        chatRoomMember.addMember(this);
    }

    public void addNotification(Notification notification) {
        notification.addMember(this);
    }

    public void addCollection(Collection collection) {
        collection.addMember(this);
    }

    public void removeCollection(Collection collection) {
        for (Collection c : collections) {
            if (c.getId().equals(collection.getId())) {
                collections.remove(c);
                break;
            }
        }
    }

    public void changeProfile(String profile) {
        this.profile = profile;
    }

    public void changePwd(String pwd) {
        this.pwd = pwd;
    }

    public void changeLastLoginTime(LocalDateTime lastLoginTime) {
        this.lastLoginTime = lastLoginTime;
    }

    public void changePhone(String phone) {
        this.phone = phone;
    }

    // 회원가입 시 전화번호랑 생년월일 안 받은 사람들 받는 용도
    public void changePhoneAndBirth(String phone, String birth) {
        this.phone = phone;
        this.birth = birth;
    }

    public void changeRole(Role role) {
        this.role = role;
    }

    public void changeVisibility(CommonVisibility visibility) {
        if (visibility != null) {
            this.visibility = visibility;
        }
    }

    public void changeAudioCallEnabled(boolean audioCallEnabled) {
        this.audioCallEnabled = audioCallEnabled;
    }

    public boolean checkProfile() {
        return this.birth.equals("1900-01-01") || this.phone.equals(" ");
    }

    @JsonIgnore
    @Column(name = "quiet_start", length = 5)
    private String quietStart;
    @JsonIgnore
    @Column(name = "quiet_end", length = 5)
    private String quietEnd;

    public void quietHours(String start, String end) {
        quietStart = start;
        quietEnd = end;
    }

    public boolean quietAt(java.time.LocalTime time) {
        if (quietStart == null || quietEnd == null) return false;
        LocalTime start = LocalTime.parse(quietStart);
        LocalTime end = LocalTime.parse(quietEnd);
        return start.isBefore(end) ? !time.isBefore(start) && time.isBefore(end)
                : !time.isBefore(start) || time.isBefore(end);
    }
}
