package com.orbit.server.domain.campaign.domain;

/**
 * 캠페인 상태. 활성 캠페인만 체크인 대상 판정과 매니페스트 발급에 쓰인다.
 *
 * <p>{@code ACTIVE} 와 {@code PAUSED} 는 서로 오갈 수 있고, {@code INACTIVE} 는 되돌릴 수 없는 종료 상태다.
 */
public enum CampaignStatus {
    ACTIVE,
    // 끝난 것이 아니라 잠시 멈춘 상태라, 재개하면 멈췄던 지점에서 이어 간다
    PAUSED,
    // 다시 활성으로 바꾸려면 중복 활성 캠페인 확인(CAMPAIGN-POL-001)을 다시 거쳐야 하므로 되돌리지 않고 새로 등록한다
    INACTIVE;

    /**
     * 이 상태에서 대상 상태로 바꿀 수 있는지 판정한다. 같은 상태로 바꾸는 것은 재시도해도 같은 결과가 되도록 허용한다.
     *
     * @param target 바꿀 상태
     * @return 바꿀 수 있으면 true
     */
    public boolean canChangeTo(CampaignStatus target) {
        return this == target || this != INACTIVE;
    }
}
