package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.event.CampaignDeletionAccepted;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.logging.LogKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 등록한 캠페인을 삭제한다. 잘못 등록했거나 더 이상 두지 않을 캠페인을 관리자가 정리하는 데 쓴다. (#239)
 *
 * <p>캠페인을 끝내는 것은 비활성화이고, 삭제는 기록까지 없애는 것이다. 대상 조건·카나리 정책과 함께 이 캠페인의 업데이트 결과·업데이트 이벤트를
 * 모두 지우므로 모니터링 집계와 차량 업데이트 이력에서도 사라진다. 진행 중(활성·일시 중지)인 캠페인은 지우지 않고, 비활성으로 끝낸 뒤에만
 * 지운다. (#274)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignDeletionService {

    private final CampaignRepository campaignRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 캠페인과 딸린 데이터를 함께 삭제한다.
     *
     * @param campaignId 캠페인 ID
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND, 활성·일시 중지면 CAMPAIGN_IN_PROGRESS
     */
    // 업데이트 결과·이벤트는 다른 컨텍스트의 테이블이라 여기서 지우지 않고 campaign 을 참조하는 FK 의 ON DELETE CASCADE 에 맡긴다.
    // 승격·상태 변경·자동 판정과 겹쳐도 지운 캠페인을 다시 고치지 않도록 그들과 같은 행 잠금을 잡는다.
    // 상태 확인과 삭제 사이에 다시 활성으로 바뀌지 않는 것은 INACTIVE 가 되돌릴 수 없는 상태이기 때문이다.
    // 비활성으로 바꾼 직후에 지우면 설치 중이던 차량이 뒤늦게 보내는 결과는 없는 캠페인이라 버려진다(UpdateResultService).
    // 결과 보고는 캠페인을 잠그지 않고 확인하므로, 확인과 저장 사이에 지우면 그 체크인은 FK 에 걸려 실패한다.
    // 관리자가 드물게 하는 정리라 체크인마다 잠금을 더하지 않는다. 차량이 다음 체크인에 같은 결과를 다시 보내면 그때 버려진다
    @Transactional
    public void delete(Long campaignId) {
        Campaign campaign = campaignRepository
                .lockById(campaignId)
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));
        if (!campaign.isDeletable()) {
            throw new BusinessException(CampaignErrorCode.CAMPAIGN_IN_PROGRESS);
        }
        // 지운 뒤에는 결과가 CASCADE 로 사라져 셀 수 없으므로, 받는 쪽이 지우기 전 같은 트랜잭션에서 세도록 먼저 알린다
        eventPublisher.publishEvent(new CampaignDeletionAccepted(campaignId));
        campaignRepository.delete(campaign);
        // 캠페인 집계와 차량 이력이 소급해서 사라지므로 원인을 찾을 수 있게 남긴다
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, campaignId)
                .log("캠페인을 삭제했습니다: campaignId={}, status={}", campaignId, campaign.getStatus());
    }
}
