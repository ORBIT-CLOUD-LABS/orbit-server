package com.orbit.server.domain.monitoring.service;

import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutProgress;
import com.orbit.server.domain.campaign.service.CampaignDetailService;
import com.orbit.server.domain.campaign.service.CampaignTargetingService;
import com.orbit.server.domain.campaign.service.TargetVehicleCriteria;
import com.orbit.server.domain.monitoring.dto.projection.ReportedVehicle;
import com.orbit.server.domain.monitoring.dto.projection.UnreportedVehicle;
import com.orbit.server.domain.monitoring.dto.result.CampaignResultCounts;
import com.orbit.server.domain.monitoring.dto.result.CampaignStats;
import com.orbit.server.domain.monitoring.repository.CampaignProgressRepository;
import com.orbit.server.global.error.BusinessException;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 캠페인 진행 현황을 조회한다.
 *
 * <p>결과 집계와 결과를 보고하지 않은 차량은 테이블에서 바로 읽고, 그 차량이 대상인지는 다른 컨텍스트인 캠페인에
 * {@link CampaignTargetingService} 로 묻는다. 버전 범위를 숫자 자리로 비교하는 규칙을 캠페인 도메인 한 곳에만 두기 위해서다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CampaignStatsService {

    private final CampaignDetailService campaignDetailService;
    private final CampaignTargetingService campaignTargetingService;
    private final CampaignProgressRepository campaignProgressRepository;
    private final Clock clock;

    /**
     * 캠페인의 성공·실패(사유별)·진행 중 차량 수를 조회한다. 카나리 캠페인이면 단계별 진행 현황을 더한다. 비활성이거나 적용 기간이 끝난
     * 캠페인도 조회한다.
     *
     * @param campaignId 캠페인 ID
     * @return 진행 현황
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND
     */
    // 결과 집계와 미보고 차량 조회 사이에 결과가 들어와 한 차량이 두 번 세이지 않도록 한 트랜잭션의 같은 스냅샷에서 읽는다
    public CampaignStats getStats(Long campaignId) {
        CampaignDetail campaign = campaignDetailService.getById(campaignId);
        CampaignResultCounts results =
                new CampaignResultCounts(campaignProgressRepository.findResultCounts(campaignId));
        List<TargetVehicleCriteria> unreported =
                campaignProgressRepository
                        .findUnreportedVehicles(campaignId, campaign.target().model())
                        .stream()
                        .map(CampaignStatsService::toCriteria)
                        .toList();
        CampaignRolloutProgress rollout = rolloutProgressOf(campaign, unreported);
        // 카나리 캠페인은 단계별 집계가 같은 기준으로 진행 중 차량을 이미 걸렀으므로 다시 거르지 않는다
        long inProgress = rollout != null
                ? rollout.inProgress()
                : campaignTargetingService.countPendingTargets(campaignId, unreported);
        return CampaignStats.of(campaignId, results, inProgress, rollout);
    }

    // 카나리 정책이 없는 캠페인은 단계별 집계에 쓸 조회를 하지 않아 지금과 같은 쿼리로 끝낸다 (#192)
    private CampaignRolloutProgress rolloutProgressOf(CampaignDetail campaign, List<TargetVehicleCriteria> unreported) {
        if (campaign.rollout() == null) {
            return null;
        }
        List<ReportedVehicleCommand> reported =
                campaignProgressRepository.findReportedVehicles(campaign.campaignId()).stream()
                        .map(CampaignStatsService::toCommand)
                        .toList();
        return campaignTargetingService
                .getRolloutProgress(campaign.campaignId(), reported, unreported, clock.instant())
                .orElse(null);
    }

    private static ReportedVehicleCommand toCommand(ReportedVehicle vehicle) {
        return new ReportedVehicleCommand(
                vehicle.externalId(), vehicle.region(), vehicle.factory(), vehicle.succeeded());
    }

    private static TargetVehicleCriteria toCriteria(UnreportedVehicle vehicle) {
        return new TargetVehicleCriteria(
                vehicle.externalId(),
                vehicle.model(),
                vehicle.hwVersion(),
                vehicle.region(),
                vehicle.factory(),
                vehicle.currentVersion());
    }
}
