package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 카나리 승격 방식과, 자동이면 그 조건. (#161) */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RolloutPromotion {

    // MySQL 방언은 enum 을 네이티브 ENUM 타입으로 매핑하므로 VARCHAR 컬럼에 맞춘다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "rollout_promotion")
    private RolloutPromotionMode mode;

    // 수동이면 null. Lombok 대신 직접 만든 getAutoCondition() 으로 읽는다
    @Embedded
    private AutoPromotionCondition autoCondition;

    /**
     * @param mode 승격 방식
     * @param autoCondition 자동 승격 조건. {@link RolloutPromotionMode#AUTO} 면 필수, {@link RolloutPromotionMode#MANUAL} 이면 null
     * @throws InvalidValueException 방식이 없거나 방식과 자동 승격 조건이 맞지 않는 경우
     */
    public RolloutPromotion(RolloutPromotionMode mode, AutoPromotionCondition autoCondition) {
        if (mode == null) {
            throw new InvalidValueException("카나리 승격 방식은 비어 있을 수 없습니다.");
        }
        if (mode == RolloutPromotionMode.AUTO && autoCondition == null) {
            throw new InvalidValueException("자동 승격은 승격 조건이 있어야 합니다.");
        }
        if (mode == RolloutPromotionMode.MANUAL && autoCondition != null) {
            throw new InvalidValueException("수동 승격은 자동 승격 조건을 받지 않습니다.");
        }
        this.mode = mode;
        this.autoCondition = autoCondition;
    }

    /**
     * @return 자동 승격 조건. 수동 승격이면 빈 값
     */
    public Optional<AutoPromotionCondition> getAutoCondition() {
        return Optional.ofNullable(autoCondition);
    }
}
