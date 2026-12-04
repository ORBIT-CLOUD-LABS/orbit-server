package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeTrigger;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자가 고른 캠페인을 일시 중지·재개·비활성화한다. 일시 중지·비활성 캠페인은 이후 체크인 대상 판정과 매니페스트 발급에서 빠지고,
 * 재개하면 다시 대상이 된다.
 *
 * <p>응답이 캠페인 상세와 같은 형식이라 상세 변환은 {@link CampaignDetailService} 에 맡긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignStatusChangeService {

    private final CampaignRepository campaignRepository;
    private final CampaignDetailService campaignDetailService;
    private final Clock clock;

    /**
     * 캠페인 상태를 바꾼다. 지금과 같은 상태면 그대로 둔다.
     *
     * @param campaignId 캠페인 ID
     * @param target 바꿀 상태
     * @return 상태를 바꾼 캠페인 상세
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND, 비활성 캠페인을 활성·일시 중지로 바꾸려 하면
     *     CAMPAIGN_STATUS_NOT_CHANGEABLE
     */
    // 잠금을 커밋까지 유지하고, 변경 감지로 저장한 상태를 같은 영속성 컨텍스트에서 상세로 읽도록 한 트랜잭션으로 묶는다
    @Transactional
    public CampaignDetail changeStatus(Long campaignId, CampaignStatus target) {
        Campaign campaign = campaignRepository
                .lockById(campaignId)
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));
        if (!campaign.canChangeStatusTo(target)) {
            throw new BusinessException(CampaignErrorCode.CAMPAIGN_STATUS_NOT_CHANGEABLE);
        }
        CampaignStatus previous = campaign.getStatus();
        campaign.changeStatus(target, clock.instant());
        // 캠페인에는 마지막 변경만 남으므로 상태 변경 이력은 로그로 남긴다 (#161)
        if (previous != target) {
            log.info(
                    "캠페인 상태를 바꿨습니다: campaignId={}, from={}, to={}, trigger={}",
                    campaignId,
                    previous,
                    target,
                    CampaignChangeTrigger.MANUAL);
        }
        return campaignDetailService.getById(campaignId);
    }
}
