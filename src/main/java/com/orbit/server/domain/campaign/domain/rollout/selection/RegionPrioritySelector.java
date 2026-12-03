package com.orbit.server.domain.campaign.domain.rollout.selection;

import java.util.Set;

/**
 * 고른 지역의 차량을 먼저 채우는 우선 방식. (#190)
 *
 * @param regions 우선할 지역. 1개 이상
 */
public record RegionPrioritySelector(Set<String> regions) implements RolloutSelector {

    public RegionPrioritySelector {
        regions = Set.copyOf(regions);
    }

    @Override
    public boolean prioritizes(String region, String factory) {
        return regions.contains(region);
    }

    @Override
    public StageCutoffs cutoffsFor(int cumulativePercent, StageAudience audience) {
        return StageCutoffs.prioritized(cumulativePercent, audience);
    }
}
