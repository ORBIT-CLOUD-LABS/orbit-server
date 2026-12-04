package com.orbit.server.domain.campaign.domain.rollout.selection;

/** 우선 그룹 없이 모든 차량을 버킷 순서로 채우는 비율 방식. 대상 수와 관계없이 단계 비율이 곧 경계다. (#190) */
public record RatioSelector() implements RolloutSelector {

    @Override
    public boolean prioritizes(String region, String factory) {
        return false;
    }

    @Override
    public StageCutoffs cutoffsFor(int cumulativePercent, StageAudience audience) {
        return StageCutoffs.uniform(cumulativePercent);
    }
}
