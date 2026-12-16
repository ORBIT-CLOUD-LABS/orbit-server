package com.orbit.server.domain.monitoring.service.listener;

import com.orbit.server.domain.campaign.domain.event.CampaignDeletionAccepted;
import com.orbit.server.domain.monitoring.dto.result.CampaignStats;
import com.orbit.server.domain.monitoring.service.CampaignStatsService;
import com.orbit.server.global.logging.LogKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 캠페인을 지우기 직전에 함께 지워질 결과 수와 아직 결과를 보고하지 않은 진행 중 차량 수를 남긴다. 삭제한 뒤에는 집계와 차량 이력이
 * 소급해서 사라지므로, 무엇이 지워졌고 뒤늦게 올 결과가 얼마나 버려질지 로그로 알 수 있게 한다. (#274)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CampaignDeletionStatsListener {

    private final CampaignStatsService campaignStatsService;

    /**
     * @param event 지울 캠페인
     */
    // 지운 뒤에는 셀 수 없으므로 삭제 트랜잭션 안에서 바로 받는다. 세다가 실패하면 삭제도 되돌려 다시 시도하게 한다
    @EventListener
    public void logStats(CampaignDeletionAccepted event) {
        CampaignStats stats = campaignStatsService.getStats(event.campaignId());
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, event.campaignId())
                .log(
                        "캠페인과 함께 결과를 지웁니다: campaignId={}, 성공={}, 실패={}, 결과 미보고 진행 중 차량={}",
                        event.campaignId(),
                        stats.succeeded(),
                        stats.failed(),
                        stats.inProgress());
    }
}
