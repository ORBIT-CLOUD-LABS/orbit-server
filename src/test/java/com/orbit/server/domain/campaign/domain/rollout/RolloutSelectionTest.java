package com.orbit.server.domain.campaign.domain.rollout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

import com.orbit.server.domain.campaign.domain.rollout.selection.FactoryPrioritySelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RatioSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RegionPrioritySelector;
import com.orbit.server.global.error.InvalidValueException;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RolloutSelectionTest {

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 비율 방식은 우선 값 없이 생성한다")
    void createsRatioWithoutPriorities() {
        RolloutSelection selection = new RolloutSelection(RolloutSelectionMethod.RATIO, null);

        assertThat(selection.getPriorityValues()).isEmpty();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 비율 방식에 우선 값을 보내면 거부한다")
    void rejectsRatioWithPriorities() {
        assertThatThrownBy(() -> new RolloutSelection(RolloutSelectionMethod.RATIO, Set.of("KR")))
                .isInstanceOf(InvalidValueException.class);
    }

    @ParameterizedTest
    @EnumSource(
            value = RolloutSelectionMethod.class,
            names = {"REGION_PRIORITY", "FACTORY_PRIORITY"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 우선 방식은 우선 값과 함께 생성한다")
    void createsPriorityWithValues(RolloutSelectionMethod method) {
        RolloutSelection selection = new RolloutSelection(method, Set.of("v-1", "v-2"));

        assertThat(selection.getPriorityValues()).containsExactlyInAnyOrder("v-1", "v-2");
    }

    @ParameterizedTest
    @EnumSource(
            value = RolloutSelectionMethod.class,
            names = {"REGION_PRIORITY", "FACTORY_PRIORITY"})
    @DisplayName("CAMPAIGN-REQ-001(#189): 우선 방식에 우선 값이 없으면 거부한다")
    void rejectsPriorityWithoutValues(RolloutSelectionMethod method) {
        assertThatThrownBy(() -> new RolloutSelection(method, Set.of())).isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> new RolloutSelection(method, null)).isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 선정 방식이 없으면 거부한다")
    void rejectsMissingMethod() {
        assertThatThrownBy(() -> new RolloutSelection(null, null)).isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 빈 우선 값이 있거나 50자를 넘으면 거부한다")
    void rejectsInvalidPriorityValue() {
        assertThatThrownBy(() -> new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of(" ")))
                .isInstanceOf(InvalidValueException.class);
        assertThatThrownBy(() -> new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("r".repeat(51))))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 대상 지역이 지정돼 있으면 우선 지역은 그 안에 있어야 한다")
    void requiresPriorityRegionsWithinTarget() {
        RolloutSelection selection = new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR"));

        assertThatCode(() -> selection.requirePrioritiesWithin(Set.of("KR", "US"), Set.of()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> selection.requirePrioritiesWithin(Set.of("US"), Set.of("KR")))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 대상 생산 공장이 지정돼 있으면 우선 공장은 그 안에 있어야 한다")
    void requiresPriorityFactoriesWithinTarget() {
        RolloutSelection selection = new RolloutSelection(RolloutSelectionMethod.FACTORY_PRIORITY, Set.of("f-1"));

        assertThatCode(() -> selection.requirePrioritiesWithin(Set.of(), Set.of("f-1", "f-2")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> selection.requirePrioritiesWithin(Set.of("f-1"), Set.of("f-2")))
                .isInstanceOf(InvalidValueException.class);
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 대상이 전체면 어떤 우선 값도 받는다")
    void acceptsAnyPriorityWhenTargetIsAll() {
        RolloutSelection selection = new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR"));

        assertThatCode(() -> selection.requirePrioritiesWithin(Set.of(), Set.of()))
                .doesNotThrowAnyException();
    }

    // 응답 변환용 읽기 getter 라 요구사항 ID 가 없다
    @Test
    @DisplayName("우선 값은 밖에서 바꿀 수 없다")
    void exposesUnmodifiablePriorities() {
        RolloutSelection selection = new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR"));

        assertThatThrownBy(() -> selection.getPriorityValues().add("US"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("#190: 선정 방식에 맞는 선정기를 우선 값과 함께 만든다")
    void createsSelectorForMethod() {
        assertAll(
                () -> assertThat(new RolloutSelection(RolloutSelectionMethod.RATIO, null).selector())
                        .isEqualTo(new RatioSelector()),
                () -> assertThat(new RolloutSelection(RolloutSelectionMethod.REGION_PRIORITY, Set.of("KR")).selector())
                        .isEqualTo(new RegionPrioritySelector(Set.of("KR"))),
                () -> assertThat(new RolloutSelection(RolloutSelectionMethod.FACTORY_PRIORITY, Set.of("ulsan"))
                                .selector())
                        .isEqualTo(new FactoryPrioritySelector(Set.of("ulsan"))));
    }
}
