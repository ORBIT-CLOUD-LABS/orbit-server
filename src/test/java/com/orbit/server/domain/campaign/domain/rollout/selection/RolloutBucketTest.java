package com.orbit.server.domain.campaign.domain.rollout.selection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RolloutBucketTest {

    private static final Long CAMPAIGN_ID = 1L;
    private static final int VEHICLES = 10_000;
    // 1만 대면 30% 의 표준편차가 0.46%p 라 ±3%p 는 우연히 벗어나지 않는다
    private static final double TOLERANCE = 0.03;

    @Test
    @DisplayName("#190: 같은 캠페인·차량이면 언제 계산해도 같은 버킷이다")
    void isDeterministic() {
        assertThat(RolloutBucket.of(CAMPAIGN_ID, "VIN0001")).isEqualTo(RolloutBucket.of(CAMPAIGN_ID, "VIN0001"));
    }

    @Test
    @DisplayName("#190: 비슷한 식별자의 차량도 버킷이 고르게 퍼진다")
    void spreadsSimilarIdsEvenly() {
        long below30Percent = vehicleIds().stream()
                .filter(id -> RolloutBucket.of(CAMPAIGN_ID, id).value() < RolloutBucket.SIZE * 3 / 10)
                .count();

        assertThat((double) below30Percent / VEHICLES).isBetween(0.30 - TOLERANCE, 0.30 + TOLERANCE);
    }

    @Test
    @DisplayName("#190: 캠페인이 다르면 먼저 받는 차량이 달라진다")
    void differsByCampaign() {
        long sameBucket = vehicleIds().stream()
                .filter(id -> RolloutBucket.of(1L, id).equals(RolloutBucket.of(2L, id)))
                .count();

        assertThat(sameBucket).isLessThan(VEHICLES / 100);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, RolloutBucket.SIZE})
    @DisplayName("#190: 버킷 범위 밖 값은 거부한다")
    void rejectsOutOfRange(int value) {
        assertThatThrownBy(() -> new RolloutBucket(value)).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<String> vehicleIds() {
        return IntStream.range(0, VEHICLES).mapToObj("VIN%05d"::formatted).toList();
    }
}
