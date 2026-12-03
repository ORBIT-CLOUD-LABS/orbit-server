package com.orbit.server.domain.campaign.domain.rollout;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import java.time.Instant;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 캠페인의 카나리 정책과 진행 상태. 현재 단계는 1 부터 센다.
 *
 * <p>상태 변경과 단계 승격을 한 행에서 조건부로 갱신할 수 있도록 별도 테이블이 아닌 캠페인 행의 컬럼에 둔다. (#161)
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CampaignRollout {

    private static final int FIRST_STAGE = 1;

    @Embedded
    private RolloutPolicy policy;

    // 정책 없는 캠페인을 읽으면 Hibernate 가 NULL 로 채우므로 래퍼 타입으로 두고 getCurrentStage() 로 읽는다
    @Column(name = "rollout_current_stage")
    private Integer currentStage;

    // 자동 승격의 최소 대기 시간을 이 시각부터 잰다
    @Column(name = "rollout_stage_started_at")
    private Instant stageStartedAt;

    /**
     * 첫 단계부터 시작하는 카나리 진행을 만든다.
     *
     * @param policy 카나리 정책. null 불가
     * @param firstStageStartedAt 첫 단계 시작 시각. null 불가
     */
    public CampaignRollout(RolloutPolicy policy, Instant firstStageStartedAt) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.stageStartedAt = Objects.requireNonNull(firstStageStartedAt, "firstStageStartedAt");
        this.currentStage = FIRST_STAGE;
    }

    /**
     * Hibernate 가 정책 없는 캠페인을 읽을 때 채운 빈 객체인지 판정한다.
     *
     * <p>Hibernate 는 컬렉션을 가진 embeddable 을 컬럼이 모두 NULL 이어도 null 이 아닌 빈 객체로 채운다. 진행 시각은 정책이 있으면
     * 항상 있으므로 이것으로 구분한다.
     *
     * @return 빈 객체면 true
     */
    public boolean isEmpty() {
        return stageStartedAt == null;
    }

    /**
     * @return 현재 단계. 1 부터 센다
     */
    public int getCurrentStage() {
        return currentStage;
    }
}
