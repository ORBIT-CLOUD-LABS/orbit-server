package com.orbit.server.domain.campaign.domain.rollout;

import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageCutoffs;
import java.util.List;
import java.util.OptionalInt;

/**
 * 카나리 캠페인의 차량을 처음 포함된 단계에 세는 집계. 진행 현황과 자동 승격·자동 중단(#193)이 "단계에 새로 포함된 차량"을 같은 규칙으로
 * 센다. {@link CampaignRollout#tally} 로 만든다. (#192)
 *
 * <p>선정기와 단계별 경계는 만들 때 한 번 정하고 차량마다 비교만 한다. 한 번의 집계에서만 쓰고 버린다.
 */
public class RolloutStageTally {

    private final RolloutSelector selector;
    // 1 단계부터 현재 단계까지의 경계. 단계가 오를수록 넓다
    private final List<StageCutoffs> cutoffsByStage;
    private final long[] succeeded;
    private final long[] failed;
    private final long[] inProgress;
    private long waiting;

    RolloutStageTally(RolloutSelector selector, List<StageCutoffs> cutoffsByStage) {
        this.selector = selector;
        this.cutoffsByStage = List.copyOf(cutoffsByStage);
        this.succeeded = new long[cutoffsByStage.size()];
        this.failed = new long[cutoffsByStage.size()];
        this.inProgress = new long[cutoffsByStage.size()];
    }

    /**
     * 결과를 보고한 차량을 센다. 지금은 현재 단계에도 포함되지 않는 차량(재등록으로 우선 그룹을 벗어난 차량)은 어느 단계에도 세지 않는다.
     *
     * @param bucket 이 캠페인에서 차량의 버킷
     * @param region 차량의 지역
     * @param factory 차량의 생산 공장
     * @param reportedSuccess 성공을 보고했으면 true
     */
    public void addResult(RolloutBucket bucket, String region, String factory, boolean reportedSuccess) {
        stageOf(bucket, region, factory).ifPresent(stage -> {
            if (reportedSuccess) {
                succeeded[stage - 1]++;
            } else {
                failed[stage - 1]++;
            }
        });
    }

    /**
     * 결과를 보고하지 않았고 아직 업데이트할 차량을 센다. 현재 단계에 포함되지 않으면 대기로 센다.
     *
     * @param bucket 이 캠페인에서 차량의 버킷
     * @param region 차량의 지역
     * @param factory 차량의 생산 공장
     */
    public void addPending(RolloutBucket bucket, String region, String factory) {
        OptionalInt stage = stageOf(bucket, region, factory);
        if (stage.isPresent()) {
            inProgress[stage.getAsInt() - 1]++;
        } else {
            waiting++;
        }
    }

    /**
     * @return 센 단계 수. 현재 단계와 같다
     */
    public int stageCount() {
        return cutoffsByStage.size();
    }

    /**
     * @param stage 단계. 1 부터 현재 단계까지
     * @return 그 단계에 새로 포함된 차량의 결과 수
     */
    public StageResults resultsAt(int stage) {
        return new StageResults(succeeded[stage - 1], failed[stage - 1]);
    }

    /**
     * @param stage 단계. 1 부터 현재 단계까지
     * @return 그 단계에 새로 포함된 진행 중 차량 수
     */
    public long inProgressAt(int stage) {
        return inProgress[stage - 1];
    }

    /**
     * @return 현재 단계에 포함되지 않은 진행 전 차량 수
     */
    public long waiting() {
        return waiting;
    }

    /**
     * 차량이 처음 포함된 단계를 판정한다. 현재 단계까지 중 차량을 포함하는 가장 낮은 단계다.
     *
     * @return 처음 포함된 단계. 1 부터 센다. 현재 단계에도 포함되지 않으면 빈 값
     */
    OptionalInt stageOf(RolloutBucket bucket, String region, String factory) {
        boolean prioritized = selector.prioritizes(region, factory);
        // 경계는 단계가 오를수록 넓어지므로, 포함하지 않는 단계를 만나면 그보다 앞 단계도 포함하지 않는다
        int stage = cutoffsByStage.size();
        if (!cutoffsByStage.get(stage - 1).includes(bucket, prioritized)) {
            return OptionalInt.empty();
        }
        while (stage > 1 && cutoffsByStage.get(stage - 2).includes(bucket, prioritized)) {
            stage--;
        }
        return OptionalInt.of(stage);
    }
}
