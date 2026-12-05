package com.orbit.server.domain.campaign.domain.rollout;

/** 카나리 자동 판정의 결론. {@link CampaignRollout#judge} 가 정한다. (#193) */
public enum RolloutJudgement {
    /** 자동 중단 기준을 넘어 캠페인을 일시 중지한다 */
    HALT,
    /** 자동 승격 조건을 모두 충족해 다음 단계를 시작한다 */
    PROMOTE,
    /** 바꾸지 않고 현재 단계에 머문다 */
    STAY
}
