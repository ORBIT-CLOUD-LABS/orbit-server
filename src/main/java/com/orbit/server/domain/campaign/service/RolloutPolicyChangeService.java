package com.orbit.server.domain.campaign.service;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotion;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.dto.command.ChangeRolloutPolicyCommand;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자가 진행 중인 카나리 캠페인의 아직 시작하지 않은 단계 비율과 승격 방식·자동 중단 기준을 바꾼다. (#161)
 *
 * <p>응답이 캠페인 상세와 같은 형식이라 상세 변환은 {@link CampaignDetailService} 에 맡긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RolloutPolicyChangeService {

    private final CampaignRepository campaignRepository;
    private final CampaignDetailService campaignDetailService;

    /**
     * 캠페인을 잠근 뒤 정책을 바꾼다. 승격(#191)·자동 판정(#193)과 같은 잠금으로 순서대로 처리하므로, 이미 시작한 단계인지는 잠근 뒤의
     * 현재 단계로 판정한다.
     *
     * @param campaignId 캠페인 ID
     * @param command 바뀐 뒤 단계 비율·승격 방식·자동 중단 기준
     * @return 정책을 바꾼 캠페인 상세
     * @throws BusinessException 캠페인이 없으면 CAMPAIGN_NOT_FOUND, 카나리 정책이 없으면 ROLLOUT_NOT_CONFIGURED, 비활성 캠페인이면
     *     ROLLOUT_POLICY_NOT_CHANGEABLE
     * @throws InvalidValueException 단계 수가 다르거나 이미 시작한 단계의 비율이 다른 경우
     */
    // 잠금을 커밋까지 유지하고, 변경 감지로 저장한 정책을 같은 영속성 컨텍스트에서 상세로 읽도록 한 트랜잭션으로 묶는다
    @Transactional
    public CampaignDetail changePolicy(Long campaignId, ChangeRolloutPolicyCommand command) {
        Campaign campaign = campaignRepository
                .lockById(campaignId)
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));
        CampaignRollout rollout = campaign.getRollout()
                .orElseThrow(() -> new BusinessException(CampaignErrorCode.ROLLOUT_NOT_CONFIGURED));
        if (campaign.getStatus() == CampaignStatus.INACTIVE) {
            throw new BusinessException(CampaignErrorCode.ROLLOUT_POLICY_NOT_CHANGEABLE);
        }
        // 바꾸면 정책 안의 값이 새 객체로 교체되므로 로그에 남길 이전 값은 참조만 잡아 둔다
        RolloutPolicy policy = rollout.getPolicy();
        RolloutStages previousStages = policy.getStages();
        RolloutPromotion previousPromotion = policy.getPromotion();
        AutoHaltCondition previousAutoHalt = policy.getAutoHalt().orElse(null);
        campaign.changeRolloutPolicy(command.stages(), command.promotion(), command.autoHalt());
        // 이력 테이블을 두지 않으므로 정책 변경 이력은 로그로 남긴다 (#161)
        log.atInfo()
                .addKeyValue(LogKeys.CAMPAIGN_ID, campaignId)
                .log(
                        "카나리 정책을 바꿨습니다: campaignId={}, currentStage={}, fromStages={}, toStages={}, "
                                + "fromPromotion={}, toPromotion={}, fromAutoPromotion={}, toAutoPromotion={}, "
                                + "fromAutoHalt={}, toAutoHalt={}",
                        campaignId,
                        rollout.getCurrentStage(),
                        previousStages.getCumulativePercents(),
                        policy.getStages().getCumulativePercents(),
                        previousPromotion.getMode(),
                        policy.getPromotion().getMode(),
                        previousPromotion.getAutoCondition().orElse(null),
                        policy.getPromotion().getAutoCondition().orElse(null),
                        previousAutoHalt,
                        policy.getAutoHalt().orElse(null));
        return campaignDetailService.getById(campaignId);
    }
}
