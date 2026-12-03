package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.vehicle.dto.projection.VehicleSpecCount;
import com.orbit.server.domain.vehicle.service.VehicleQueryService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 카나리 단계가 시작될 때 캠페인 대상 차량 수와 우선 그룹 크기를 센다. 등록(첫 단계)과 승격(#191)이 단계 경계를 계산하기 전에 쓴다. (#190)
 *
 * <p>체크인마다 세지 않도록 단계 시작 때만 부른다. 다른 컨텍스트인 Vehicle 은 {@link VehicleQueryService} 로만 읽는다.
 */
@Component
@RequiredArgsConstructor
public class RolloutAudienceCounter {

    private final VehicleQueryService vehicleQueryService;

    /**
     * 현재 버전 범위는 보지 않는다. 이 캠페인으로 업데이트한 차량이 범위를 벗어나 단계가 오를수록 대상 수가 줄어들지 않게 한다.
     *
     * @param target 캠페인 대상 차종·HW 버전·지역·생산 공장
     * @param selector 우선 그룹을 판정할 선정기
     * @return 대상 차량 수와 그중 우선 그룹 크기
     */
    // 차량을 한 대씩 읽지 않도록 스펙 조합별 수만 받는다. 대상·우선 그룹은 체크인 판정과 같은 규칙(값을 정확히 비교, UNKNOWN 공장 제외)이
    // 되도록 SQL 이 아닌 CampaignTarget 과 선정기로 판정한다 (#184)
    public StageAudience count(CampaignTarget target, RolloutSelector selector) {
        List<VehicleSpecCount> targets = vehicleQueryService.countBySpecOfModel(target.getModel()).stream()
                .filter(spec -> target.includes(spec.model(), spec.hwVersion(), spec.region(), spec.factory()))
                .toList();
        long total = targets.stream().mapToLong(VehicleSpecCount::count).sum();
        long priority = targets.stream()
                .filter(spec -> selector.prioritizes(spec.region(), spec.factory()))
                .mapToLong(VehicleSpecCount::count)
                .sum();
        return new StageAudience(total, priority);
    }
}
