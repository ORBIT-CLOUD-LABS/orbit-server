package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.global.error.InvalidValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RolloutPromotionTest {

    private static final AutoPromotionCondition CONDITION = new AutoPromotionCondition(95, 10, 60);

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 수동 승격은 자동 승격 조건 없이 생성한다")
    void createsManualWithoutCondition() {
        RolloutPromotion promotion = new RolloutPromotion(RolloutPromotionMode.MANUAL, null);

        assertThat(promotion.getAutoCondition()).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 자동 승격은 승격 조건과 함께 생성한다")
    void createsAutoWithCondition() {
        RolloutPromotion promotion = new RolloutPromotion(RolloutPromotionMode.AUTO, CONDITION);

        assertThat(promotion.getAutoCondition()).contains(CONDITION);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 자동 승격에 승격 조건이 없으면 거부한다")
    void rejectsAutoWithoutCondition() {
        assertThatThrownBy(() -> new RolloutPromotion(RolloutPromotionMode.AUTO, null))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 수동 승격에 자동 승격 조건을 보내면 거부한다")
    void rejectsManualWithCondition() {
        assertThatThrownBy(() -> new RolloutPromotion(RolloutPromotionMode.MANUAL, CONDITION))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 승격 방식이 없으면 거부한다")
    void rejectsMissingMode() {
        assertThatThrownBy(() -> new RolloutPromotion(null, null)).isInstanceOf(InvalidValueException.class);
    }
}
