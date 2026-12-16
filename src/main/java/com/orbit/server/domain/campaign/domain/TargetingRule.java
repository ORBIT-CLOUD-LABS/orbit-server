package com.orbit.server.domain.campaign.domain;

import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageGate;
import java.time.Instant;
import java.util.Objects;

/**
 * 캠페인이 차량을 대상으로 보는지 가르는 규칙. 대상 조건·적용 기간과 카나리 현재 단계를 함께 본다. (VEHICLE-POL-001, #190)
 *
 * <p>체크인 대상 판정과 매니페스트 발급이 이 규칙 하나로 판정한다. 둘이 어긋나면 체크인은 대상이라고 하고 매니페스트는 거부해 차량이
 * 체크인과 거부를 오가므로 규칙을 따로 두지 않는다.
 *
 * <p>엔티티에 묶이지 않은 복사본이라, 체크인 대상 판정이 캐시해 두고 트랜잭션 밖에서 여러 요청이 함께 써도 된다. (#273)
 *
 * @param campaignId 캠페인 ID. null 불가
 * @param condition 대상 조건과 적용 기간. 지연 로딩 컬렉션이 없는 복사본. null 불가
 * @param stageGate 카나리 현재 단계. 정책이 없으면 모든 차량이 포함되는 단계. null 불가
 */
public record TargetingRule(Long campaignId, CampaignCondition condition, StageGate stageGate) {

    public TargetingRule {
        Objects.requireNonNull(campaignId, "campaignId");
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(stageGate, "stageGate");
    }

    /**
     * 차량이 대상 조건·적용 기간을 만족하고 카나리 현재 단계에 포함되는지 판정한다. 활성 여부와 목표 버전은 호출하는 쪽이 본다.
     *
     * @param externalId 차량이 보낸 식별자. 카나리 버킷을 정하는 해시에 쓴다
     * @param vehicle 판정할 차량
     * @param now 판정 시각
     * @return 대상이면 true
     */
    public boolean admits(String externalId, TargetVehicle vehicle, Instant now) {
        return condition.matches(vehicle, now)
                && stageGate.includes(
                        RolloutBucket.of(campaignId, externalId),
                        vehicle.attributes().region(),
                        vehicle.attributes().factory());
    }
}
