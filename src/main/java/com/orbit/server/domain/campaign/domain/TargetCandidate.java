package com.orbit.server.domain.campaign.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * 체크인 대상 후보인 활성 캠페인. 대상 판정 규칙과 배포할 목표 버전을 함께 둔다. (VEHICLE-POL-001)
 *
 * <p>캠페인을 등록하거나 상태를 바꿀 때만 바뀌는 값이라 체크인 대상 판정이 차종별로 캐시해 둔다. (#273)
 *
 * @param rule 대상 판정 규칙. null 불가
 * @param target 캠페인 ID 와 목표 버전. null 불가
 */
public record TargetCandidate(TargetingRule rule, TargetCampaign target) {

    public TargetCandidate {
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(target, "target");
    }

    /**
     * 차량이 이 캠페인의 대상이고 현재 버전보다 높은 버전을 받을 수 있는지 판정한다.
     *
     * @param externalId 차량이 보낸 식별자
     * @param vehicle 판정할 차량
     * @param now 판정 시각
     * @return 대상이면 true
     */
    // 대개 차량은 이미 목표 버전이라, 카나리 버킷 해시를 계산하는 규칙보다 버전 비교를 먼저 한다
    public boolean targets(String externalId, TargetVehicle vehicle, Instant now) {
        return target.upgrades(vehicle.currentVersion()) && rule.admits(externalId, vehicle, now);
    }
}
