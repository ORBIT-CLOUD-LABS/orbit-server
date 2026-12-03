package com.orbit.server.domain.monitoring.service.stream;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

class DashboardStreamMetricsTest {

    private final VehicleStatusSubscribers subscribers =
            new VehicleStatusSubscribers(JsonMapper.builder().build(), Runnable::run);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @BeforeEach
    void bindMetrics() {
        new DashboardStreamMetrics(subscribers).bindTo(registry);
    }

    @Test
    @DisplayName("연결된 대시보드 SSE 수를 gauge 로 내보내고, 연결이 빠지면 줄어든다")
    void followsConnectionCount() {
        assertThat(connections()).isZero();

        SseEmitter first = new SseEmitter();
        subscribers.add(first);
        subscribers.add(new SseEmitter());
        assertThat(connections()).isEqualTo(2);

        subscribers.remove(first);
        assertThat(connections()).isEqualTo(1);
    }

    private double connections() {
        return registry.get(DashboardStreamMetrics.CONNECTIONS).gauge().value();
    }
}
