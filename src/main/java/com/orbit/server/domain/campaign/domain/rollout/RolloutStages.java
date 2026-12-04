package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.global.error.InvalidValueException;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

/**
 * 카나리 단계별 누적 배포 비율(%). n 번째 값은 n 단계까지 업데이트를 받는 차량이 캠페인 대상 전체에서 차지하는 비율이다.
 *
 * <p>선정 방식과 관계없이 비율은 항상 "대상 전체 중 %" 다. 마지막 단계에서 대상 전체에 배포되도록 마지막 값은 100 이어야 한다. (#161)
 */
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RolloutStages {

    // 선택지 조회 API 가 화면 검증에 쓰도록 공개한다
    public static final int MIN_STAGE_COUNT = 3;
    public static final int MAX_STAGE_COUNT = 5;
    public static final int MIN_PERCENT = 1;
    public static final int FULL_PERCENT = 100;
    // 체크인 판정이 차종의 활성 캠페인마다 단계를 읽으므로 CampaignTarget 의 대상 컬렉션과 같은 크기로 한 번에 읽는다 (#155)
    private static final int BATCH_SIZE = 100;

    // 밖에서 바꿀 수 없게 Lombok 대신 직접 만든 getCumulativePercents() 로 읽는다
    @ElementCollection
    @BatchSize(size = BATCH_SIZE)
    @CollectionTable(name = "campaign_rollout_stage", joinColumns = @JoinColumn(name = "campaign_id"))
    @OrderColumn(name = "stage_order")
    @Column(name = "cumulative_percent")
    private List<Integer> cumulativePercents = new ArrayList<>();

    /**
     * @param cumulativePercents 단계 순서대로의 누적 비율. 3~5개, 각 값은 1~100 정수, 앞 단계보다 커야 하고 마지막은 100
     * @throws InvalidValueException 단계 수·비율 범위·증가 순서·마지막 값 규칙을 어긴 경우
     */
    public RolloutStages(List<Integer> cumulativePercents) {
        requireStageCount(cumulativePercents);
        requireIncreasingPercentsInRange(cumulativePercents);
        if (cumulativePercents.getLast() != FULL_PERCENT) {
            throw new InvalidValueException("카나리 마지막 단계의 비율은 " + FULL_PERCENT + " 이어야 합니다.");
        }
        // JPA 가 컬렉션을 감싸 관리하므로 불변 컬렉션이 아닌 복사본을 둔다
        this.cumulativePercents = new ArrayList<>(cumulativePercents);
    }

    /**
     * @return 단계 순서대로의 누적 비율. 수정할 수 없다
     */
    public List<Integer> getCumulativePercents() {
        return Collections.unmodifiableList(cumulativePercents);
    }

    /**
     * @param stage 단계. 1 부터 센다
     * @return 그 단계의 누적 비율(%)
     * @throws IllegalArgumentException 단계가 1 보다 작거나 단계 수보다 큰 경우
     */
    public int cumulativePercentAt(int stage) {
        requireStageWithin(stage);
        return cumulativePercents.get(stage - 1);
    }

    /**
     * @param stage 단계. 1 부터 센다
     * @return 마지막 단계면 true. 마지막 단계는 대상 전체에 배포하므로 다음 단계가 없다
     * @throws IllegalArgumentException 단계가 1 보다 작거나 단계 수보다 큰 경우
     */
    public boolean isLast(int stage) {
        requireStageWithin(stage);
        return stage == cumulativePercents.size();
    }

    /**
     * 진행 중에 이 단계 비율을 바꾼 값으로 바꿀 수 있는지 확인한다. 단계 수는 그대로이고, 이미 시작한 단계(1~현재 단계)의 비율도 그대로여야
     * 한다. 시작한 단계가 그대로이고 비율이 엄격 증가하므로 남은 단계도 현재 단계 비율보다 낮아지지 않는다. (#161)
     *
     * @param changed 바꾼 단계 비율. 비율 범위·증가 순서·마지막 값 규칙은 이미 지킨 값이다
     * @param currentStage 현재 단계. 1 부터 센다
     * @throws InvalidValueException 단계 수가 다르거나 이미 시작한 단계의 비율이 다른 경우
     */
    public void requireChangeableTo(RolloutStages changed, int currentStage) {
        requireStageWithin(currentStage);
        if (changed.cumulativePercents.size() != cumulativePercents.size()) {
            throw new InvalidValueException("진행 중인 카나리의 단계 수는 바꿀 수 없습니다.");
        }
        if (!changed.cumulativePercents.subList(0, currentStage).equals(cumulativePercents.subList(0, currentStage))) {
            throw new InvalidValueException("이미 시작한 카나리 단계의 비율은 바꿀 수 없습니다.");
        }
    }

    /**
     * @param stage 단계. 1 부터 센다
     * @return 정책에 있는 단계면 true
     */
    public boolean contains(int stage) {
        return stage >= 1 && stage <= cumulativePercents.size();
    }

    private void requireStageWithin(int stage) {
        if (!contains(stage)) {
            throw new IllegalArgumentException("단계는 1~" + cumulativePercents.size() + " 사이여야 합니다: " + stage);
        }
    }

    private static void requireStageCount(List<Integer> percents) {
        if (percents == null || percents.size() < MIN_STAGE_COUNT || percents.size() > MAX_STAGE_COUNT) {
            throw new InvalidValueException("카나리 단계는 " + MIN_STAGE_COUNT + "~" + MAX_STAGE_COUNT + "개여야 합니다.");
        }
    }

    private static void requireIncreasingPercentsInRange(List<Integer> percents) {
        int previous = 0;
        for (Integer percent : percents) {
            if (percent == null || percent < MIN_PERCENT || percent > FULL_PERCENT) {
                throw new InvalidValueException("카나리 단계 비율은 " + MIN_PERCENT + "~" + FULL_PERCENT + " 사이 정수여야 합니다.");
            }
            if (percent <= previous) {
                throw new InvalidValueException("카나리 단계 비율은 앞 단계보다 커야 합니다.");
            }
            previous = percent;
        }
    }
}
