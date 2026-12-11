package spring.study.playground.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record AvatarPosition(@Column(name = "position_x") Double x,
                            @Column(name = "position_z") Double z,
                            @Column(name = "facing_angle") Double angle) {
    public boolean isValid() {
        return x != null && z != null && angle != null
                && Double.isFinite(x) && Double.isFinite(z) && Math.abs(angle) <= Math.PI;
    }
}
