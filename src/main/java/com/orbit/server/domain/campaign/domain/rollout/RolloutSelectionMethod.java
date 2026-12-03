package com.orbit.server.domain.campaign.domain.rollout;

/**
 * 카나리 단계마다 대상 차량 중 어떤 차량부터 포함할지 정하는 방식. (#161)
 *
 * <p>우선 방식도 단계 비율은 "대상 전체 중 %" 다. 고른 지역·공장 차량이 먼저 채워지고, 나머지는 {@link #RATIO} 와 같은 순서로 채운다.
 */
public enum RolloutSelectionMethod {
    /** 차량 external_id 해시 순서. 같은 차량은 단계가 바뀌어도 포함 여부가 흔들리지 않는다 */
    RATIO,
    /** 고른 지역의 차량부터 */
    REGION_PRIORITY,
    /** 고른 생산 공장의 차량부터 */
    FACTORY_PRIORITY;

    /**
     * @return 우선할 지역·공장을 함께 받아야 하는 방식이면 true
     */
    public boolean prioritizes() {
        return this != RATIO;
    }
}
