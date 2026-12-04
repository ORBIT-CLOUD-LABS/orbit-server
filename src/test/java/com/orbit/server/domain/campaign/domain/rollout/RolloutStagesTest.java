package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orbit.server.global.error.InvalidValueException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class RolloutStagesTest {

    @ParameterizedTest
    @ValueSource(strings = {"1,10,100", "5,20,50,100", "1,2,3,4,100"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 단계가 3~5개이고 엄격히 증가하며 마지막이 100 이면 생성한다")
    void createsValidStages(String percents) {
        List<Integer> values = parse(percents);

        assertThat(new RolloutStages(values).getCumulativePercents()).isEqualTo(values);
    }

    @ParameterizedTest
    @ValueSource(strings = {"10,100", "1,2,3,4,5,100"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 단계가 3개보다 적거나 5개보다 많으면 거부한다")
    void rejectsStageCountOutOfRange(String percents) {
        assertThatThrownBy(() -> new RolloutStages(parse(percents))).isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 단계가 없으면 거부한다")
    void rejectsMissingStages() {
        assertThatThrownBy(() -> new RolloutStages(null)).isInstanceOf(InvalidValueException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0,10,100", "1,10,101"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 비율이 1~100 밖이면 거부한다")
    void rejectsPercentOutOfRange(String percents) {
        assertThatThrownBy(() -> new RolloutStages(parse(percents))).isInstanceOf(InvalidValueException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"10,10,100", "50,10,100"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 비율이 앞 단계보다 크지 않으면 거부한다")
    void rejectsNotIncreasingPercents(String percents) {
        assertThatThrownBy(() -> new RolloutStages(parse(percents))).isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 마지막 단계가 100 이 아니면 거부한다")
    void rejectsLastStageBelowFull() {
        assertThatThrownBy(() -> new RolloutStages(List.of(1, 10, 99))).isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 비어 있는 비율이 있으면 거부한다")
    void rejectsNullPercent() {
        assertThatThrownBy(() -> new RolloutStages(Arrays.asList(1, null, 100)))
                .isInstanceOf(InvalidValueException.class);
    }

    // 응답 변환용 읽기 getter 라 요구사항 ID 가 없다
    @Test
    @DisplayName("단계 비율은 밖에서 바꿀 수 없고 입력 목록을 바꿔도 영향받지 않는다")
    void keepsPercentsUnmodifiable() {
        List<Integer> input = new ArrayList<>(List.of(1, 10, 100));
        RolloutStages stages = new RolloutStages(input);

        input.set(0, 5);

        assertThat(stages.getCumulativePercents()).containsExactly(1, 10, 100);
        assertThatThrownBy(() -> stages.getCumulativePercents().add(100))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("#190: 단계(1 부터)의 누적 비율과 마지막 단계인지 알려 준다")
    void tellsPercentAndLastByStage() {
        RolloutStages stages = new RolloutStages(List.of(5, 30, 100));

        assertThat(stages.cumulativePercentAt(1)).isEqualTo(5);
        assertThat(stages.cumulativePercentAt(3)).isEqualTo(100);
        assertThat(stages.isLast(2)).isFalse();
        assertThat(stages.isLast(3)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    @DisplayName("#190: 없는 단계를 물으면 거부한다")
    void rejectsStageOutOfRange(int stage) {
        RolloutStages stages = new RolloutStages(List.of(5, 30, 100));

        assertThatThrownBy(() -> stages.cumulativePercentAt(stage)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stages.isLast(stage)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {"1 | 5,50,100", "1 | 5,6,100", "2 | 5,30,100", "3 | 5,30,100"})
    @DisplayName("#191: 이미 시작한 단계의 비율이 그대로면 남은 단계 비율을 바꿀 수 있다")
    void allowsChangingUnstartedStages(int currentStage, String changed) {
        RolloutStages stages = new RolloutStages(List.of(5, 30, 100));

        assertThatCode(() -> stages.requireChangeableTo(new RolloutStages(parse(changed)), currentStage))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {"1 | 6,30,100", "2 | 5,31,100", "2 | 5,29,100", "3 | 5,30,99,100"})
    @DisplayName("#191: 이미 시작한 단계의 비율을 바꾸거나 단계 수를 바꾸면 거부한다")
    void rejectsChangingStartedStagesOrCount(int currentStage, String changed) {
        RolloutStages stages = new RolloutStages(List.of(5, 30, 100));

        assertThatThrownBy(() -> stages.requireChangeableTo(new RolloutStages(parse(changed)), currentStage))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("#191: 1 부터 단계 수까지만 정책에 있는 단계다")
    void containsOnlyStagesWithinCount() {
        RolloutStages stages = new RolloutStages(List.of(5, 30, 100));

        assertThat(stages.contains(1)).isTrue();
        assertThat(stages.contains(3)).isTrue();
        assertThat(stages.contains(0)).isFalse();
        assertThat(stages.contains(4)).isFalse();
    }

    private static List<Integer> parse(String percents) {
        return Arrays.stream(percents.split(",")).map(Integer::valueOf).toList();
    }
}
