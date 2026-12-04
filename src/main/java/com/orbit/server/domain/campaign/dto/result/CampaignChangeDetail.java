package com.orbit.server.domain.campaign.dto.result;

import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.RolloutVerdict;
import java.time.Instant;

/**
 * 캠페인의 마지막 상태 변경 사유. 다른 컨텍스트가 캠페인 domain 을 참조하지 않도록 동작·주체는 이름으로 넘긴다. (#191, #192)
 *
 * @param action 바꾼 동작(PROMOTED, PAUSED, RESUMED, DEACTIVATED)
 * @param trigger 바꾼 쪽(MANUAL, AUTO)
 * @param changedAt 바꾼 시각
 * @param successCount 자동 판정이 근거로 쓴 성공 보고 수. 수동이면 null
 * @param failureCount 자동 판정이 근거로 쓴 실패 보고 수. 수동이면 null
 */
public record CampaignChangeDetail(
        String action, String trigger, Instant changedAt, Integer successCount, Integer failureCount) {

    static CampaignChangeDetail of(CampaignChange change) {
        RolloutVerdict verdict = change.verdict();
        return new CampaignChangeDetail(
                change.action().name(),
                change.trigger().name(),
                change.changedAt(),
                verdict == null ? null : verdict.successCount(),
                verdict == null ? null : verdict.failureCount());
    }
}
