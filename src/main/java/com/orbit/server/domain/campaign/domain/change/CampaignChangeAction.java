package com.orbit.server.domain.campaign.domain.change;

/** 캠페인의 상태나 카나리 단계를 바꾼 동작. 마지막 변경 사유({@link CampaignChange})에 남긴다. (#161) */
public enum CampaignChangeAction {
    /** 카나리 다음 단계로 올렸다 */
    PROMOTED,
    /** 일시 중지했다 */
    PAUSED,
    /** 일시 중지한 캠페인을 다시 활성으로 바꿨다 */
    RESUMED,
    /** 비활성으로 끝냈다 */
    DEACTIVATED
}
