package com.orbit.server.domain.campaign.dto.response;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutStages;
import com.orbit.server.domain.campaign.dto.response.RolloutOptionsResponse.DefaultStages;
import com.orbit.server.domain.campaign.dto.response.RolloutOptionsResponse.NumberOption;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// 기본값이 서버 검증 규칙을 어기면 화면이 처음 채운 값으로 등록할 때 400 이 나므로 도메인 규칙으로 확인한다
class RolloutOptionsResponseTest {

    private final RolloutOptionsResponse options = RolloutOptionsResponse.current();

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 지원하는 단계 수마다 기본 누적 비율이 있고 모두 단계 규칙을 지킨다")
    void defaultStagesCoverEveryStageCountAndAreValid() {
        NumberOption stageCount = options.stageCount();

        assertThat(options.defaultStages())
                .extracting(DefaultStages::stageCount)
                .containsExactlyElementsOf(IntStream.rangeClosed(stageCount.min(), stageCount.max())
                        .boxed()
                        .toList());
        options.defaultStages()
                .forEach(defaults -> assertThat(new RolloutStages(defaults.stages()).getCumulativePercents())
                        .hasSize(defaults.stageCount()));
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 자동 승격·자동 중단 기본값은 각 조건의 범위 규칙을 지킨다")
    void defaultConditionsAreValid() {
        RolloutOptionsResponse.AutoPromotionOptions promotion = options.autoPromotion();
        RolloutOptionsResponse.AutoHaltOptions halt = options.autoHalt();

        assertThatCode(() -> new AutoPromotionCondition(
                        promotion.minSuccessRate().defaultValue(),
                        promotion.minReportCount().defaultValue(),
                        promotion.minWaitMinutes().defaultValue()))
                .doesNotThrowAnyException();
        assertThatCode(() -> new AutoHaltCondition(
                        halt.maxFailureRate().defaultValue(),
                        halt.minReportCount().defaultValue()))
                .doesNotThrowAnyException();
    }
}
