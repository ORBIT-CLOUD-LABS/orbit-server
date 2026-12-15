package com.orbit.server.domain.update.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class VehicleProgressTest {

    @ParameterizedTest
    @EnumSource(
            value = UpdateProgress.class,
            names = {"DOWNLOADING", "INSTALLING"})
    @DisplayName("받거나 설치하는 중이면 진행 중인 캠페인을 함께 둔다")
    void keepsCampaignWhileUpdating(UpdateProgress stage) {
        assertThat(new VehicleProgress(stage, 7L).campaignId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("대기 중인 차량에 온 캠페인은 받는 중으로 보이지 않도록 버린다")
    void dropsCampaignWhenIdle() {
        assertThat(new VehicleProgress(UpdateProgress.IDLE, 7L))
                .isEqualTo(new VehicleProgress(UpdateProgress.IDLE, null));
    }

    @Test
    @DisplayName("진행 단계를 알 수 없으면 캠페인도 버린다")
    void dropsCampaignWhenUnknown() {
        assertThat(new VehicleProgress(null, 7L)).isEqualTo(VehicleProgress.UNKNOWN);
    }
}
