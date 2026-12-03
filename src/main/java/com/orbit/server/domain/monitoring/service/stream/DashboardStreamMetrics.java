package com.orbit.server.domain.monitoring.service.stream;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/**
 * 이 pod 에 연결된 대시보드 SSE 수를 {@code orbit_dashboard_stream_connections} 메트릭으로 내보낸다.
 *
 * <p>연결은 pod 마다 따로 잡히므로 값도 pod 별이다. 전체 연결 수는 pod 를 합쳐 본다.
 */
@Component
class DashboardStreamMetrics implements MeterBinder {

    static final String CONNECTIONS = "orbit.dashboard.stream.connections";

    private final VehicleStatusSubscribers subscribers;

    DashboardStreamMetrics(VehicleStatusSubscribers subscribers) {
        this.subscribers = subscribers;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder(CONNECTIONS, subscribers, VehicleStatusSubscribers::size)
                .description("이 pod 에 연결된 대시보드 SSE 수")
                .register(registry);
    }
}
