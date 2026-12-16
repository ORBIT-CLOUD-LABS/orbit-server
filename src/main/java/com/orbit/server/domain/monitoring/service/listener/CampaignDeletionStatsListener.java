package com.orbit.server.domain.monitoring.service.listener;

import com.orbit.server.domain.campaign.domain.event.CampaignDeletionAccepted;
import com.orbit.server.domain.monitoring.dto.result.CampaignResultCounts;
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

    private static final String UNKNOWN = "알 수 없음";

    private final CampaignStatsService campaignStatsService;

    /**
     * @param event 지울 캠페인
     */
    // 지운 뒤에는 셀 수 없으므로 삭제 트랜잭션 안에서 바로 받는다. 결과 수는 가벼운 집계라 삭제 트랜잭션에서 세고,
    // 진행 중 차량 수는 무거워 별도 트랜잭션에서 센다. 로그를 남기려다 삭제를 막지 않도록 진행 중 차량 수는 실패해도 삭제를 이어 간다
    @EventListener
    public void logStats(CampaignDeletionAccepted event) {
        CampaignResultCounts results = campaignStatsService.getResultCounts(event.campaignId());
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, event.campaignId())
                .log(
                        "캠페인과 함께 결과를 지웁니다: campaignId={}, 성공={}, 실패={}, 결과 미보고 진행 중 차량={}",
                        event.campaignId(),
                        results.succeeded(),
                        results.failed(),
                        countInProgress(event.campaignId()));
    }

    private Object countInProgress(Long campaignId) {
        try {
            return campaignStatsService.countInProgress(campaignId);
        } catch (RuntimeException e) {
            log.atWarn()
                    .addKeyValue(LogKeys.CAMPAIGN_ID, campaignId)
                    .log(
                            "삭제할 캠페인의 진행 중 차량 수를 세지 못했습니다: campaignId={}, exception={}",
                            campaignId,
                            e.getClass().getSimpleName());
            return UNKNOWN;
        }
    }
}
