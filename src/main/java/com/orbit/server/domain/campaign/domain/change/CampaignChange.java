package com.orbit.server.domain.campaign.domain.change;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 캠페인의 마지막 상태 변경 사유. 상태 변경(일시 중지·재개·비활성화)과 카나리 단계 승격을 무엇이 언제 했는지 남긴다.
 *
 * <p>이력 테이블을 두지 않기로 해 마지막 한 건만 캠페인 행에 둔다. 지난 변경은 구조화 로그로 남긴다. (#161)
 *
 * @param action 바꾼 동작. null 불가
 * @param trigger 바꾼 쪽. null 불가
 * @param changedAt 바꾼 시각. null 불가
 * @param verdict 자동 판정의 근거 수치. 자동({@link CampaignChangeTrigger#AUTO})이면 필수, 수동이면 null
 */
@Embeddable
public record CampaignChange(
        // MySQL 방언은 enum 을 네이티브 ENUM 타입으로 매핑하므로 VARCHAR 컬럼에 맞춘다
        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR) @Column(name = "last_change_action")
        CampaignChangeAction action,

        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR) @Column(name = "last_change_trigger")
        CampaignChangeTrigger trigger,

        @Column(name = "last_changed_at") Instant changedAt,
        @Embedded RolloutVerdict verdict) {

    /**
     * @throws IllegalArgumentException 자동인데 판정 수치가 없거나, 수동인데 판정 수치가 있는 경우
     */
    public CampaignChange {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(changedAt, "changedAt");
        if ((trigger == CampaignChangeTrigger.AUTO) != (verdict != null)) {
            throw new IllegalArgumentException("판정 수치는 자동 변경에만 남깁니다: trigger=" + trigger);
        }
    }

    /**
     * 관리자가 바꾼 변경.
     *
     * @param action 바꾼 동작
     * @param changedAt 바꾼 시각
     * @return 판정 수치 없는 수동 변경
     */
    public static CampaignChange manual(CampaignChangeAction action, Instant changedAt) {
        return new CampaignChange(action, CampaignChangeTrigger.MANUAL, changedAt, null);
    }

    /**
     * 스케줄러의 카나리 판정이 바꾼 변경. (#193)
     *
     * @param action 바꾼 동작
     * @param changedAt 바꾼 시각
     * @param verdict 판정의 근거 수치. null 불가
     * @return 판정 수치를 남긴 자동 변경
     */
    public static CampaignChange auto(CampaignChangeAction action, Instant changedAt, RolloutVerdict verdict) {
        return new CampaignChange(action, CampaignChangeTrigger.AUTO, changedAt, verdict);
    }
}
