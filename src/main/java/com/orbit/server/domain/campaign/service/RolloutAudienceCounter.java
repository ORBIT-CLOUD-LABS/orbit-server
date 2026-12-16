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
 * 캠페인 대상 차량 수와 우선 그룹 크기를 센다. 등록(첫 단계)과 승격(#191)이 단계 경계를 계산하기 전에 쓰고, 진행 현황이 경계를 저장하지 않은
 * 앞 단계를 다시 계산할 때 쓴다. 관리자가 등록 전에 대상 차량 수를 조회할 때도 같은 규칙으로 센다. (#190, #192, #277)
 *
 * <p>체크인 경로에서는 부르지 않는다. 체크인마다 세면 #155 에서 줄인 비용이 다시 늘어난다. 다른 컨텍스트인 Vehicle 은
 * {@link VehicleQueryService} 로만 읽는다.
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
    // 우선 그룹도 체크인 판정과 같은 규칙(값을 정확히 비교, UNKNOWN 공장 제외)이 되도록 SQL 이 아닌 선정기로 판정한다 (#184)
    public StageAudience count(CampaignTarget target, RolloutSelector selector) {
        List<VehicleSpecCount> targets = targetSpecsOf(target);
        long priority = targets.stream()
                .filter(spec -> selector.prioritizes(spec.region(), spec.factory()))
                .mapToLong(VehicleSpecCount::count)
                .sum();
        return new StageAudience(sum(targets), priority);
    }

    /**
     * 캠페인을 등록하기 전에 대상 차량 수만 센다. 같은 대상 조건으로 등록한 캠페인의 단계 대상 수와 같은 값이 나오도록
     * {@link #count(CampaignTarget, RolloutSelector)} 와 같은 판정을 쓴다. (#277)
     *
     * @param target 캠페인 대상 차종·HW 버전·지역·생산 공장
     * @return 대상 차량 수. 차종에 차량이 없으면 0
     */
    public long countTargets(CampaignTarget target) {
        return sum(targetSpecsOf(target));
    }

    // 차량을 한 대씩 읽지 않도록 스펙 조합별 수만 받는다. 대상은 체크인 판정과 같은 규칙(값을 정확히 비교)이 되도록 SQL 이 아닌
    // CampaignTarget 으로 판정한다 (#184)
    private List<VehicleSpecCount> targetSpecsOf(CampaignTarget target) {
        return vehicleQueryService.countBySpecOfModel(target.getModel()).stream()
                .filter(spec -> target.includes(spec.attributes()))
                .toList();
    }

    private static long sum(List<VehicleSpecCount> specs) {
        return specs.stream().mapToLong(VehicleSpecCount::count).sum();
    }
}
