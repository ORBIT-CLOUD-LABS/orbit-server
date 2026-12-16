package com.orbit.server.domain.monitoring.service;

import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.command.TargetVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutProgress;
import com.orbit.server.domain.campaign.service.CampaignDetailService;
import com.orbit.server.domain.campaign.service.CampaignTargetingService;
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
import org.springframework.transaction.annotation.Propagation;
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
        CampaignResultCounts results = getResultCounts(campaignId);
        List<TargetVehicleCommand> unreported = unreportedVehiclesOf(campaign);
        CampaignRolloutProgress rollout = rolloutProgressOf(campaign, unreported);
        // 카나리 캠페인은 단계별 집계가 같은 기준으로 진행 중 차량을 이미 걸렀으므로 다시 거르지 않는다
        long inProgress = rollout != null
                ? rollout.inProgress()
                : campaignTargetingService.countPendingTargets(campaignId, unreported);
        return CampaignStats.of(campaignId, results, inProgress, rollout);
    }

    /**
     * 캠페인의 결과·실패 사유별 차량 수만 센다. 결과 테이블의 집계 쿼리 하나라 캠페인 삭제처럼 다른 트랜잭션 안에서도 부담 없이 부른다.
     * (#274)
     *
     * @param campaignId 캠페인 ID
     * @return 결과·실패 사유별 차량 수. 결과가 없으면 0 건
     */
    public CampaignResultCounts getResultCounts(Long campaignId) {
        return new CampaignResultCounts(campaignProgressRepository.findResultCounts(campaignId));
    }

    /**
     * 결과를 보고하지 않은 진행 중 차량 수를 별도 트랜잭션에서 센다. 캠페인 삭제 로그에 쓴다. (#274)
     *
     * <p>카나리 캠페인은 아직 단계에 포함되지 않은 차량도 센다. 결과 수와 단계별 집계는 하지 않는다.
     *
     * @param campaignId 캠페인 ID
     * @return 진행 중 차량 수
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND
     */
    // 차종의 미보고 차량을 모두 읽어 판정하는 무거운 집계라 부르는 쪽 트랜잭션과 나눈다. 여기서 실패해도 부르는 쪽 트랜잭션이
    // rollback-only 로 표시되지 않아, 부르는 쪽이 예외를 잡고 하던 일을 이어 갈 수 있다
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public long countInProgress(Long campaignId) {
        CampaignDetail campaign = campaignDetailService.getById(campaignId);
        return campaignTargetingService.countPendingTargets(campaignId, unreportedVehiclesOf(campaign));
    }

    private List<TargetVehicleCommand> unreportedVehiclesOf(CampaignDetail campaign) {
        return campaignProgressRepository
                .findUnreportedVehicles(campaign.campaignId(), campaign.target().model())
                .stream()
                .map(CampaignStatsService::toCommand)
                .toList();
    }

    // 카나리 정책이 없는 캠페인은 단계별 집계에 쓸 조회를 하지 않아 지금과 같은 쿼리로 끝낸다 (#192)
    private CampaignRolloutProgress rolloutProgressOf(CampaignDetail campaign, List<TargetVehicleCommand> unreported) {
        if (campaign.rollout() == null) {
            return null;
        }
        List<ReportedVehicleCommand> reported =
                campaignProgressRepository.findReportedVehicles(campaign.campaignId()).stream()
                        .map(ReportedVehicle::toCommand)
                        .toList();
        return campaignTargetingService
                .getRolloutProgress(campaign.campaignId(), reported, unreported, clock.instant())
                .orElse(null);
    }

    private static TargetVehicleCommand toCommand(UnreportedVehicle vehicle) {
        return new TargetVehicleCommand(vehicle.externalId(), vehicle.attributes(), vehicle.currentVersion());
    }
}
