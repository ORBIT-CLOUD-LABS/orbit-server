package com.orbit.server.domain.monitoring.service.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class RolloutJudgePropertiesTest {

    private static final String INTERVAL = "orbit.campaign.rollout.judge.interval=";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(RolloutJudgeConfig.class);

    @Test
    @DisplayName("#193: 설정한 판정 주기를 읽는다")
    void bindsInterval() {
        contextRunner
                .withPropertyValues(INTERVAL + "1m")
                .run(context -> assertThat(context.getBean(RolloutJudgeProperties.class))
                        .isEqualTo(new RolloutJudgeProperties(Duration.ofMinutes(1))));
    }

    @Test
    @DisplayName("#193: 판정 주기가 0 이면 앱을 띄우지 않는다")
    void failsWithZeroInterval() {
        contextRunner
                .withPropertyValues(INTERVAL + "0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("#193: 판정 주기가 없으면 앱을 띄우지 않는다")
    void failsWithoutInterval() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }
}
