package com.orbit.server.domain.campaign.dto.result;

import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionProgress;
import java.util.OptionalDouble;

/**
 * 현재 단계의 자동 승격 조건 충족 정도. 다른 컨텍스트가 캠페인 domain 을 참조하지 않도록 값으로 풀어 넘긴다. (#192)
 *
 * @param successRate 현재 단계에 새로 포함된 차량이 보고한 결과 중 성공 비율(%). 표시용이며 충족 여부는 {@code successRateMet} 으로
 *     판단한다. 보고가 없으면 null
 * @param minSuccessRate 최소 성공률(%)
 * @param successRateMet 성공률이 최소 성공률 이상이면 true
 * @param reportCount 현재 단계에 새로 포함된 차량의 결과 보고 수
 * @param minReportCount 최소 결과 보고 수
 * @param reportCountMet 보고 수가 최소 결과 보고 수 이상이면 true
 * @param elapsedMinutes 현재 단계 시작 뒤 지난 시간(분). 1분 미만은 버린다
 * @param minWaitMinutes 최소 대기 시간(분)
 * @param waitMet 최소 대기 시간이 지났으면 true
 * @param satisfied 세 조건을 모두 충족하면 true
 */
public record AutoPromotionProgressDetail(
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

    static AutoPromotionProgressDetail of(AutoPromotionProgress progress) {
        OptionalDouble successRate = progress.results().successRate();
        return new AutoPromotionProgressDetail(
                successRate.isPresent() ? successRate.getAsDouble() : null,
                progress.condition().minSuccessRate(),
                progress.successRateMet(),
                progress.results().reportCount(),
                progress.condition().minReportCount(),
                progress.reportCountMet(),
                progress.elapsed().toMinutes(),
                progress.condition().minWaitMinutes(),
                progress.waitMet(),
                progress.satisfied());
    }
}
