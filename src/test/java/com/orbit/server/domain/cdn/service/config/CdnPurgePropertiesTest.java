package com.orbit.server.domain.cdn.service.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class CdnPurgePropertiesTest {

    private static final String RETENTION = "orbit.cdn.purge.retention=";
    private static final String CLEANUP_INTERVAL = "orbit.cdn.purge.cleanup-interval=";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(CdnPurgeConfig.class)
            .withPropertyValues(RETENTION + "7d", CLEANUP_INTERVAL + "1h");

    @Test
    @DisplayName("#269: 설정한 보관 기간과 정리 주기를 읽는다")
    void bindsRetentionAndInterval() {
        contextRunner.run(context -> assertThat(context.getBean(CdnPurgeProperties.class))
                .isEqualTo(new CdnPurgeProperties(Duration.ofDays(7), Duration.ofHours(1))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s"})
    @DisplayName("#269: 보관 기간이 0 이하면 앱을 띄우지 않는다")
    void failsWithNonPositiveRetention(String retention) {
        contextRunner
                .withPropertyValues(RETENTION + retention)
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s"})
    @DisplayName("#269: 정리 주기가 0 이하면 앱을 띄우지 않는다")
    void failsWithNonPositiveInterval(String interval) {
        contextRunner
                .withPropertyValues(CLEANUP_INTERVAL + interval)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("#269: 설정이 없으면 앱을 띄우지 않는다")
    void failsWithoutSettings() {
        new ApplicationContextRunner()
                .withUserConfiguration(CdnPurgeConfig.class)
                .run(context -> assertThat(context).hasFailed());
    }
}
