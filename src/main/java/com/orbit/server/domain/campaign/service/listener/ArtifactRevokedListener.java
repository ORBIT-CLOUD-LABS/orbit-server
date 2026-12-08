package com.orbit.server.domain.campaign.service.listener;

import com.orbit.server.domain.artifact.domain.event.ArtifactRevoked;
import com.orbit.server.domain.campaign.service.CampaignStatusChangeService;
import com.orbit.server.global.logging.LogKeys;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 파일을 폐기하면 그 파일을 배포하던 진행 중 캠페인을 비활성으로 끝낸다. (#220)
 *
 * <p>폐기가 커밋된 뒤 같은 요청 안에서 처리해, 관리자가 폐기 응답을 받을 때는 캠페인도 정리돼 있게 한다. 여기서 실패해도 폐기한 파일은
 * 체크인 대상 판정·매니페스트 발급·캠페인 등록에서 이미 빠지므로 배포는 막혀 있다. 남은 캠페인은 폐기를 다시 요청하면 다시 끝낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ArtifactRevokedListener {

    private final CampaignStatusChangeService campaignStatusChangeService;

    /**
     * @param event 폐기한 파일
     */
    // 폐기가 롤백되면 캠페인을 끝내지 않도록 커밋 뒤에만 처리한다
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void deactivateCampaigns(ArtifactRevoked event) {
        List<Long> campaignIds;
        try {
            campaignIds = campaignStatusChangeService.findInProgressIdsUsing(event.artifactId());
        } catch (RuntimeException e) {
            // 커밋 뒤 예외는 Spring 이 어느 파일의 폐기였는지 없이 로그만 남기므로, 다시 폐기할 파일을 알 수 있게 직접 남긴다
            log.atError()
                    .addKeyValue(LogKeys.ARTIFACT_ID, event.artifactId())
                    .setCause(e)
                    .log("폐기한 파일을 배포하던 캠페인을 찾지 못했습니다: artifactId={}", event.artifactId());
            return;
        }
        for (Long campaignId : campaignIds) {
            deactivate(campaignId, event.artifactId());
        }
    }

    // 폐기는 이미 커밋됐으므로 한 캠페인의 실패로 폐기 응답을 실패로 만들거나 나머지 캠페인을 건너뛰지 않는다
    private void deactivate(Long campaignId, Long artifactId) {
        try {
            campaignStatusChangeService.deactivateForRevokedArtifact(campaignId);
        } catch (RuntimeException e) {
            log.atError()
                    .addKeyValue(LogKeys.CAMPAIGN_ID, campaignId)
                    .addKeyValue(LogKeys.ARTIFACT_ID, artifactId)
                    .setCause(e)
                    .log("폐기한 파일을 배포하던 캠페인을 비활성으로 바꾸지 못했습니다: campaignId={}, artifactId={}", campaignId, artifactId);
        }
    }
}
