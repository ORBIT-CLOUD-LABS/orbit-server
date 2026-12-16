package com.orbit.server.domain.campaign.domain.rollout.selection;

import java.util.Objects;

/**
 * 카나리 현재 단계에 포함되는 차량을 가른다. 선정 방식으로 우선 그룹인지 가리고 그 그룹의 경계와 버킷을 비교한다. (#190)
 *
 * <p>엔티티에 묶이지 않은 값이라 체크인 대상 판정이 캐시해 두고 여러 요청에서 함께 써도 된다. (#273)
 *
 * @param selector 선정 방식. null 불가
 * @param cutoffs 현재 단계의 경계. null 불가
 */
public record StageGate(RolloutSelector selector, StageCutoffs cutoffs) {

    private static final int FULL_PERCENT = 100;
    private static final StageGate ALL = new StageGate(new RatioSelector(), StageCutoffs.uniform(FULL_PERCENT));

    public StageGate {
        Objects.requireNonNull(selector, "selector");
        Objects.requireNonNull(cutoffs, "cutoffs");
    }

    /**
     * 모든 차량이 포함되는 단계. 카나리 정책 없이 전체에 배포하는 캠페인에 쓴다.
     *
     * @return 100% 단계
     */
    public static StageGate all() {
        return ALL;
    }

    /**
     * @param bucket 이 캠페인에서 차량의 버킷
     * @param region 차량의 지역
     * @param factory 차량의 생산 공장
     * @return 현재 단계에 포함되면 true
     */
    public boolean includes(RolloutBucket bucket, String region, String factory) {
        return cutoffs.includes(bucket, selector.prioritizes(region, factory));
    }
}
