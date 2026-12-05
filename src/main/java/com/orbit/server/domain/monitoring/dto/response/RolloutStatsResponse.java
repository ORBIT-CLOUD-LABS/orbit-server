package com.orbit.server.domain.monitoring.dto.response;

import com.orbit.server.domain.campaign.dto.result.AutoPromotionProgressDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignChangeDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutProgress;
import com.orbit.server.domain.campaign.dto.result.StageProgress;
import java.time.Instant;
import java.util.List;

/**
 * 카나리 캠페인의 단계별 진행 현황. 차량은 처음 포함된 단계에만 센다. (#192)
 *
 * <p>현재 단계의 수는 정확하다. 우선 선정 방식에서 직전 단계보다 앞 단계의 수는 지금 대상 수로 다시 계산한 경계로 가른 근삿값이다.
 * 단계별 {@code inProgress} 와 {@code waiting} 을 더하면 진행 현황의 {@code inProgress} 다.
 *
 * @param status 캠페인 상태(ACTIVE, PAUSED, INACTIVE)
 * @param currentStage 현재 단계. 1 부터 센다
 * @param stageStartedAt 현재 단계 시작 시각
 * @param stages 1 단계부터 현재 단계까지의 진행 현황. 단계 순서
 * @param waiting 결과를 보고하지 않았고 대상 조건에 맞으며 아직 목표 버전이 아니지만, 현재 단계에 포함되지 않은 차량 수
 * @param autoPromotion 현재 단계의 자동 승격 조건 충족 정도. 수동 승격이면 없다
 * @param lastChange 마지막 상태 변경 사유. 아직 상태를 바꾼 적 없으면 없다
 */
public record RolloutStatsResponse(
        String status,
        int currentStage,
        Instant stageStartedAt,
        List<StageStats> stages,
        long waiting,
        AutoPromotion autoPromotion,
        LastChange lastChange) {

    /**
     * 캠페인의 마지막 상태 변경. 이력은 두지 않고 마지막 한 건만 보여 준다. (#161)
     *
     * @param action 바꾼 동작(PROMOTED, PAUSED, RESUMED, DEACTIVATED)
     * @param trigger 바꾼 쪽. 관리자면 MANUAL, 자동 승격·자동 중단(#193)이면 AUTO
     * @param changedAt 바꾼 시각
     * @param successCount 자동 판정이 근거로 쓴 현재 단계의 성공 보고 수. 수동이면 없다
     * @param failureCount 자동 판정이 근거로 쓴 현재 단계의 실패 보고 수. 수동이면 없다
     */
    public record LastChange(
            String action, String trigger, Instant changedAt, Integer successCount, Integer failureCount) {

        static LastChange from(CampaignChangeDetail change) {
            if (change == null) {
                return null;
            }
            return new LastChange(
                    change.action(),
                    change.trigger(),
                    change.changedAt(),
                    change.successCount(),
                    change.failureCount());
        }
    }

    /**
     * 한 단계에 새로 포함된 차량의 진행 현황. {@code targetVehicles = succeeded + failed + inProgress} 다.
     *
     * @param stage 단계. 1 부터 센다
     * @param cumulativePercent 이 단계까지의 누적 비율(%)
     * @param targetVehicles 이 단계에 새로 포함된 대상 차량 수
     * @param succeeded 업데이트에 성공한 차량 수
     * @param failed 업데이트에 실패한 차량 수
     * @param inProgress 결과를 보고하지 않았고 대상 조건에 맞으며 아직 목표 버전이 아닌 차량 수
     */
    public record StageStats(
            int stage, int cumulativePercent, long targetVehicles, long succeeded, long failed, long inProgress) {

        static StageStats from(StageProgress stage) {
            return new StageStats(
                    stage.stage(),
                    stage.cumulativePercent(),
                    stage.targetVehicles(),
                    stage.succeeded(),
                    stage.failed(),
                    stage.inProgress());
        }
    }

    /**
     * 현재 단계에 새로 포함된 차량 기준의 자동 승격 조건 충족 정도. 세 조건을 모두 충족하면 자동 승격한다.
     *
     * @param successRate 보고한 결과 중 성공 비율(%). 반올림하지 않은 표시용 값이다. 충족 여부는 경계값에서 어긋나지 않게
     *     {@code successRateMet} 으로 판단한다. 보고가 없으면 없다
     * @param minSuccessRate 최소 성공률(%)
     * @param successRateMet 성공률이 최소 성공률 이상이면 true
     * @param reportCount 결과 보고 수
     * @param minReportCount 최소 결과 보고 수
     * @param reportCountMet 보고 수가 최소 결과 보고 수 이상이면 true
     * @param elapsedMinutes 현재 단계 시작 뒤 지난 시간(분)
     * @param minWaitMinutes 최소 대기 시간(분)
     * @param waitMet 최소 대기 시간이 지났으면 true
     * @param satisfied 세 조건을 모두 충족하면 true
     */
    public record AutoPromotion(
            Double successRate,
            int minSuccessRate,
            boolean successRateMet,
            long reportCount,
            int minReportCount,
            boolean reportCountMet,
            long elapsedMinutes,
            int minWaitMinutes,
            boolean waitMet,
            boolean satisfied) {

        static AutoPromotion from(AutoPromotionProgressDetail progress) {
            if (progress == null) {
                return null;
            }
            return new AutoPromotion(
                    progress.successRate(),
                    progress.minSuccessRate(),
                    progress.successRateMet(),
                    progress.reportCount(),
                    progress.minReportCount(),
                    progress.reportCountMet(),
                    progress.elapsedMinutes(),
                    progress.minWaitMinutes(),
                    progress.waitMet(),
                    progress.satisfied());
        }
    }

    static RolloutStatsResponse from(CampaignRolloutProgress rollout) {
        if (rollout == null) {
            return null;
        }
        return new RolloutStatsResponse(
                rollout.status(),
                rollout.currentStage(),
                rollout.stageStartedAt(),
                rollout.stages().stream().map(StageStats::from).toList(),
                rollout.waiting(),
                AutoPromotion.from(rollout.autoPromotion()),
                LastChange.from(rollout.lastChange()));
    }
}
