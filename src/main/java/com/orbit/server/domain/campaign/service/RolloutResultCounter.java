package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStageTally;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 결과를 보고한 차량을 처음 포함된 카나리 단계에 센다. 진행 현황(#192)과 자동 승격·자동 중단 판정(#193)이 이 한 곳을 같이 써서, 화면에
 * 보이는 수치와 판정 수치가 어긋나지 않게 한다.
 *
 * <p>대상 수는 세지 않고 받는다. 자동 승격은 같은 대상 수로 다음 단계 경계도 계산하므로, 캠페인 행을 잠근 동안 집계 쿼리를 한 번만
 * 돌리게 한다.
 */
@Component
public class RolloutResultCounter {

    /**
     * @param campaign 카나리 정책이 있는 캠페인
     * @param rollout 캠페인의 카나리 정책과 진행 상태
     * @param audience 지금 센 대상 수. 경계를 저장하지 않은 앞 단계를 다시 계산하는 데 쓴다 ({@link CampaignRollout#tally})
     * @param reported 이 캠페인에 결과를 보고한 차량
     * @return 결과 보고를 단계별로 센 집계. 진행 중 차량은 아직 세지 않았다
     */
    public RolloutStageTally count(
            Campaign campaign, CampaignRollout rollout, StageAudience audience, List<ReportedVehicleCommand> reported) {
        RolloutStageTally tally = rollout.tally(audience);
        reported.forEach(vehicle -> tally.addResult(
                campaign.rolloutBucketOf(vehicle.externalId()),
                vehicle.region(),
                vehicle.factory(),
                vehicle.succeeded()));
        return tally;
    }
}
