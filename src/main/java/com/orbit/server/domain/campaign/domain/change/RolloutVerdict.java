package com.orbit.server.domain.campaign.domain.change;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 자동 판정(#193)이 근거로 쓴 결과 보고 수. 현재 단계에 새로 포함된 차량 기준이다. (#161)
 *
 * <p>비율이 아닌 건수를 남긴다. 성공률·실패율·결과 보고 수는 건수에서 다시 계산할 수 있지만, 비율만 남기면 표본 크기를 알 수 없다.
 *
 * @param successCount 성공 보고 수. 0 이상
 * @param failureCount 실패 보고 수. 0 이상
 */
@Embeddable
public record RolloutVerdict(
        @Column(name = "last_change_success_count") int successCount,
        @Column(name = "last_change_failure_count") int failureCount) {

    public RolloutVerdict {
        if (successCount < 0 || failureCount < 0) {
            throw new IllegalArgumentException("결과 보고 수는 0 이상이어야 합니다: " + successCount + "/" + failureCount);
        }
    }
}
