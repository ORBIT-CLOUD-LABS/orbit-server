package com.orbit.server.domain.monitoring.service.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import com.orbit.server.domain.monitoring.controller.DashboardVehicleController;
import com.orbit.server.domain.monitoring.service.VehicleStatusQueryService;
import com.orbit.server.domain.monitoring.service.VehicleStatusStreamService;
import com.orbit.server.domain.monitoring.service.VehicleUpdateHistoryService;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class DashboardStreamMetricsConfigTest {

    private static final String OTHER_URI = "/api/v1/dashboard/vehicles/{vehicleId}";

    // 설정 파일(application.yml)의 히스토그램 설정을 읽는 Boot 필터와 함께 띄운다
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(MetricsAutoConfiguration.class))
            .withUserConfiguration(DashboardStreamMetricsConfig.class);

    @Test
    @DisplayName("대시보드 SSE 요청은 HTTP 지연 히스토그램을 내보내지 않고, 다른 요청은 내보낸다")
    void excludesStreamFromHistogram() {
        contextRunner.run(context -> {
            assertThat(publishesHistogram(context, DashboardStreamMetricsConfig.STREAM_URI))
                    .isFalse();
            assertThat(publishesHistogram(context, OTHER_URI)).isTrue();
        });
    }

    @Test
    @DisplayName("거르는 uri 가 대시보드 SSE 컨트롤러의 매핑 패턴과 같다")
    void matchesStreamMapping() throws Exception {
        VehicleStatusStreamService streamService = mock(VehicleStatusStreamService.class);
        given(streamService.subscribe(Optional.empty())).willReturn(new SseEmitter());
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new DashboardVehicleController(
                        mock(VehicleStatusQueryService.class), streamService, mock(VehicleUpdateHistoryService.class)))
                .build();

        mockMvc.perform(get(DashboardStreamMetricsConfig.STREAM_URI).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andExpect(request()
                        .attribute(
                                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                                DashboardStreamMetricsConfig.STREAM_URI));
    }

    // SimpleMeterRegistry 는 집계용 버킷을 만들지 않고 Prometheus 레지스트리는 런타임 의존성이라, 레지스트리 대신 Boot 가 필터를
    // 등록하는 순서(orderedStream)대로 필터를 적용해 최종 분포 설정을 본다
    private boolean publishesHistogram(ApplicationContext context, String uri) {
        Meter.Id id = new Meter.Id(
                DashboardStreamMetricsConfig.HTTP_SERVER_REQUESTS,
                Tags.of(DashboardStreamMetricsConfig.URI_TAG, uri),
                null,
                null,
                Meter.Type.TIMER);
        DistributionStatisticConfig config = DistributionStatisticConfig.NONE;
        for (MeterFilter filter :
                context.getBeanProvider(MeterFilter.class).orderedStream().toList()) {
            DistributionStatisticConfig filtered = filter.configure(id, config);
            if (filtered != null) {
                config = filtered;
            }
        }
        return Boolean.TRUE.equals(config.isPercentileHistogram());
    }
}
