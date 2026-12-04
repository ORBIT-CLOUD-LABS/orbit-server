package com.orbit.server.domain.campaign.domain.change;

/** 캠페인 변경을 일으킨 쪽. (#161) */
public enum CampaignChangeTrigger {
    /** 관리자가 API 로 바꿨다 */
    MANUAL,
    /** 스케줄러가 카나리 판정으로 바꿨다 (#193). 판정 수치({@link RolloutVerdict})를 함께 남긴다 */
    AUTO
}
