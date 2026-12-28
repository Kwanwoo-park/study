package spring.study.oauth.dto;

import lombok.Builder;
import lombok.Getter;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
public class OAuthAttributes {
    private final Map<String, Object> attributes;
    private final String nameAttributeKey;
    private final String name;
    private final String email;
    private final String picture;

    @Builder
    public OAuthAttributes(Map<String, Object> attributes, String nameAttributeKey, String name, String email, String picture) {
        this.attributes = attributes;
        this.nameAttributeKey = nameAttributeKey;
        this.name = name;
        this.email = email;
        this.picture = picture;
    }

    public static OAuthAttributes of(String registrationId, String userNameAttributeName, Map<String, Object> attributes) {
        boolean naver = "naver".equals(registrationId);
        Map<String, Object> profile = naver ? naverProfile(attributes) : attributes;
        return OAuthAttributes.builder()
                .name((String) profile.get("name"))
                .email((String) profile.get("email"))
                .picture((String) profile.get(naver ? "profile_image" : "picture"))
                .attributes(profile)
                .nameAttributeKey(naver ? "id" : userNameAttributeName)
                .build();
    }

    private static Map<String, Object> naverProfile(Map<String, Object> attributes) {
        if (!(attributes.get("response") instanceof Map<?, ?> response)) {
            throw new IllegalArgumentException("네이버 회원 정보가 없습니다.");
        }
        Map<String, Object> profile = new LinkedHashMap<>();
        for (Map.Entry<?, ?> field : response.entrySet()) {
            if (field.getKey() instanceof String key) profile.put(key, field.getValue());
        }
        return profile;
    }

    public Member toEntity() {
        return Member.builder()
                .email(email)
                .pwd(" ")
                .name(name)
                .role(Role.USER)
                .profile(Member.DEFAULT_PROFILE)
                .phone(" ")
                .birth("1900-01-01")
                .build();
    }
}
