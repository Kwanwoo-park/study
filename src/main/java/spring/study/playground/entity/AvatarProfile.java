package spring.study.playground.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;

public record AvatarProfile(AvatarLook look, String characterName, @JsonIgnore AvatarPosition position,
                            BattleElement element) {
    public static final AvatarProfile DEFAULT = new AvatarProfile(AvatarLook.DEFAULT, null);

    public AvatarProfile(AvatarLook look, String characterName) {
        this(look, characterName, null, null);
    }

    public AvatarProfile(AvatarLook look, String characterName, AvatarPosition position) {
        this(look, characterName, position, null);
    }

    public String displayName(String defaultName) {
        return characterName == null ? defaultName : characterName;
    }
}
