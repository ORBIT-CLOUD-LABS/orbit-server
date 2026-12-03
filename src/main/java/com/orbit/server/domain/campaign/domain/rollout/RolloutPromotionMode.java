package com.orbit.server.domain.campaign.domain.rollout;

/** 카나리 다음 단계로 넘어가는 방식. {@link #AUTO} 여도 관리자가 수동으로 승격할 수 있다. (#161) */
public enum RolloutPromotionMode {
    /** 관리자가 승격할 때만 넘어간다 */
    MANUAL,
    /** {@link AutoPromotionCondition} 을 모두 만족하면 넘어간다 */
    AUTO
}
