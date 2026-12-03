package com.orbit.server.domain.monitoring.service.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 대시보드 SSE 요청을 HTTP 지연 히스토그램에서 뺀다.
 *
 * <p>SSE 요청은 연결이 끊길 때 한 건으로 기록되어 기록된 시간이 지연이 아니라 연결 유지 시간이다. 버킷에 넣으면 거의 모두 {@code +Inf} 로
 * 들어가 시계열만 늘고, uri 를 거르지 않은 백분위를 끌어올린다. 요청 수·합계·최댓값은 그대로 남긴다.
 */
@Configuration(proxyBeanMethods = false)
class DashboardStreamMetricsConfig {

    static final String HTTP_SERVER_REQUESTS = "http.server.requests";
    static final String URI_TAG = "uri";

    // uri 태그는 컨트롤러 매핑 패턴이다. controller 를 참조하지 않도록 문자열로 두고, 매핑이 바뀌면 테스트가 깨지게 한다
    static final String STREAM_URI = "/api/v1/dashboard/vehicles/stream";

    // 설정 파일의 히스토그램 설정(PropertiesMeterFilter, @Order(0))보다 뒤에 적용되어야 덮어쓸 수 있으므로 순서를 정하지 않는다
    @Bean
    MeterFilter dashboardStreamHistogramFilter() {
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
                if (!isDashboardStream(id)) {
                    return config;
                }
                return DistributionStatisticConfig.builder()
                        .percentilesHistogram(false)
                        .build()
                        .merge(config);
            }
        };
    }

    private static boolean isDashboardStream(Meter.Id id) {
        return HTTP_SERVER_REQUESTS.equals(id.getName()) && STREAM_URI.equals(id.getTag(URI_TAG));
    }
}
