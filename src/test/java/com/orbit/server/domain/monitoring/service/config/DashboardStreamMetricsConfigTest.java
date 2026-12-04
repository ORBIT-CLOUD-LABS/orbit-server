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
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusMetricsExportAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusOutputFormat;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusScrapeEndpoint;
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
    private static final Duration REQUEST_DURATION = Duration.ofMillis(50);
    private static final String BUCKET_METRIC = "http_server_requests_seconds_bucket";
    private static final Pattern BUCKET_BOUND = Pattern.compile("le=\"([^\"]+)\"");

    // 설정 파일(application.yml)의 히스토그램 설정을 읽는 Boot 필터, 운영과 같은 Prometheus 레지스트리와 함께 띄운다
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(
                    MetricsAutoConfiguration.class, PrometheusMetricsExportAutoConfiguration.class))
            .withUserConfiguration(DashboardStreamMetricsConfig.class);

    @Test
    @DisplayName("대시보드 SSE 요청이 기록된 뒤에도 Prometheus 수집이 성공한다")
    void scrapesAfterStreamRequest() {
        contextRunner.run(context -> {
            recordRequest(context, OTHER_URI);
            recordRequest(context, DashboardStreamMetricsConfig.STREAM_URI);

            WebEndpointResponse<byte[]> response = scrape(context);

            assertThat(response.getStatus()).isEqualTo(WebEndpointResponse.STATUS_OK);
        });
    }

    @Test
    @DisplayName("대시보드 SSE 요청은 가장 큰 버킷 하나만 내보내고, 다른 요청은 여러 버킷을 내보낸다")
    void collapsesStreamHistogramToSingleBucket() {
        contextRunner.run(context -> {
            recordRequest(context, OTHER_URI);
            recordRequest(context, DashboardStreamMetricsConfig.STREAM_URI);

            String body = new String(scrape(context).getBody(), StandardCharsets.UTF_8);

            assertThat(bucketBounds(body, DashboardStreamMetricsConfig.STREAM_URI))
                    .containsExactly("10.0", "+Inf");
            assertThat(bucketBounds(body, OTHER_URI)).hasSizeGreaterThan(2).endsWith("10.0", "+Inf");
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

    private static void recordRequest(ApplicationContext context, String uri) {
        Timer.builder(DashboardStreamMetricsConfig.HTTP_SERVER_REQUESTS)
                .tag(DashboardStreamMetricsConfig.URI_TAG, uri)
                .register(context.getBean(MeterRegistry.class))
                .record(REQUEST_DURATION);
    }

    // Prometheus 레지스트리는 런타임 의존성이라 직접 부르지 못하므로, 수집기가 실제로 호출하는 actuator 엔드포인트로 출력한다
    private static WebEndpointResponse<byte[]> scrape(ApplicationContext context) {
        return context.getBean(PrometheusScrapeEndpoint.class).scrape(PrometheusOutputFormat.CONTENT_TYPE_004, null);
    }

    private static List<String> bucketBounds(String body, String uri) {
        return body.lines()
                .filter(line -> line.startsWith(BUCKET_METRIC) && line.contains("uri=\"" + uri + "\""))
                .map(line -> {
                    Matcher matcher = BUCKET_BOUND.matcher(line);
                    assertThat(matcher.find()).isTrue();
                    return matcher.group(1);
                })
                .toList();
    }
}
