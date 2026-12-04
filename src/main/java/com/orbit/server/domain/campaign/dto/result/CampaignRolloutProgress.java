package com.orbit.server.domain.campaign.dto.result;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionProgress;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 카나리 캠페인의 단계별 진행 현황. 진행 현황 API 와 자동 승격·자동 중단(#193)이 같은 집계를 쓴다. (#192)
 *
 * <p>단계별 수는 차량이 처음 포함된 단계에만 센다. 단계별 진행 중 수와 {@code waiting} 을 더하면 캠페인 전체의 진행 중 차량 수다.
 *
 * @param status 캠페인 상태. 다른 컨텍스트가 캠페인 domain 을 참조하지 않도록 이름으로 넘긴다. null 불가
 * @param currentStage 현재 단계. 1 부터 센다
 * @param stageStartedAt 현재 단계 시작 시각. null 불가
 * @param stages 1 단계부터 현재 단계까지의 진행 현황. 단계 순서
 * @param waiting 결과를 보고하지 않았고 대상 조건에 맞으며 아직 목표 버전이 아니지만, 현재 단계에 포함되지 않은 차량 수
 * @param autoPromotion 현재 단계의 자동 승격 조건 충족 정도. 수동 승격이면 null
 * @param lastChange 마지막 상태 변경 사유(#191). 아직 상태를 바꾼 적 없으면 null
 */
public record CampaignRolloutProgress(
        String status,
        int currentStage,
        Instant stageStartedAt,
        List<StageProgress> stages,
        long waiting,
        AutoPromotionProgressDetail autoPromotion,
        CampaignChangeDetail lastChange) {

    public CampaignRolloutProgress {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(stageStartedAt, "stageStartedAt");
        stages = List.copyOf(stages);
    }

    /**
     * @return 캠페인 전체의 진행 중 차량 수. 단계별 진행 중 수와 대기를 더한다. {@code countPendingTargets} 와 같은 값이다
     */
    public long inProgress() {
        return stages.stream().mapToLong(StageProgress::inProgress).sum() + waiting;
    }

    /**
     * @param campaign 카나리 정책이 있는 캠페인
     * @param rollout 캠페인의 카나리 정책과 진행 상태
     * @param stages 1 단계부터 현재 단계까지의 진행 현황
     * @param waiting 현재 단계에 포함되지 않은 진행 전 차량 수
     * @param autoPromotion 자동 승격 충족 정도. 수동 승격이면 null
     * @return 카나리 진행 현황
     */
    public static CampaignRolloutProgress of(
            Campaign campaign,
            CampaignRollout rollout,
            List<StageProgress> stages,
            long waiting,
            AutoPromotionProgress autoPromotion) {
        return new CampaignRolloutProgress(
                campaign.getStatus().name(),
                rollout.getCurrentStage(),
                rollout.getStageStartedAt(),
                stages,
                waiting,
                autoPromotion == null ? null : AutoPromotionProgressDetail.of(autoPromotion),
                campaign.getLastChange().map(CampaignChangeDetail::of).orElse(null));
    }
}
