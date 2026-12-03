package com.orbit.server.domain.campaign.domain.rollout.selection;

import java.util.Set;

/**
 * 고른 생산 공장의 차량을 먼저 채우는 우선 방식. 공장을 모르는 차량은 우선 그룹에 넣지 않고 버킷 순서로만 채운다. (#190)
 *
 * @param factories 우선할 생산 공장. 1개 이상
 */
public record FactoryPrioritySelector(Set<String> factories) implements RolloutSelector {

    // 공장을 받기 전에 등록한 차량의 공장 값이다(V10, VehicleSpec). 실제 어느 공장인지 모르므로 우선 값으로 골랐더라도 우선하지 않는다
    private static final String UNKNOWN_FACTORY = "UNKNOWN";

    public FactoryPrioritySelector {
        factories = Set.copyOf(factories);
    }

    @Override
    public boolean prioritizes(String region, String factory) {
        return !UNKNOWN_FACTORY.equals(factory) && factories.contains(factory);
    }

    @Override
    public StageCutoffs cutoffsFor(int cumulativePercent, StageAudience audience) {
        return StageCutoffs.prioritized(cumulativePercent, audience);
    }
}
