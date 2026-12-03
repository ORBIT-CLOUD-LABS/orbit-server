package com.orbit.server.domain.campaign.domain.rollout.selection;

/**
 * 카나리 선정 방식. 어떤 차량을 우선 그룹으로 먼저 채우고, 단계 비율을 어떤 버킷 경계로 바꿀지 정한다. (#161, #190)
 *
 * <p>차량 순서는 방식과 관계없이 {@link RolloutBucket} 이 정한다. 방식마다 다른 것은 우선 그룹과 경계 계산뿐이다.
 */
public sealed interface RolloutSelector permits RatioSelector, RegionPrioritySelector, FactoryPrioritySelector {

    /**
     * 차량이 우선 그룹인지 판정한다. 체크인 판정과 단계 시작 때 우선 그룹 크기를 셀 때 같은 규칙을 쓴다.
     *
     * @param region 차량의 지역
     * @param factory 차량의 생산 공장
     * @return 우선 그룹이면 true. 비율 방식이면 항상 false
     */
    boolean prioritizes(String region, String factory);

    /**
     * @param cumulativePercent 단계의 누적 비율(%). 1~100
     * @param audience 단계 시작 때 센 대상 수
     * @return 이 단계의 버킷 경계
     */
    StageCutoffs cutoffsFor(int cumulativePercent, StageAudience audience);
}
