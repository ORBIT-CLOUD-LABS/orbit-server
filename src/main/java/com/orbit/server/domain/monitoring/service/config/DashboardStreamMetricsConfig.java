package com.orbit.server.domain.monitoring.service.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 대시보드 SSE 요청의 HTTP 지연 히스토그램을 가장 큰 버킷 하나로 줄인다.
 *
 * <p>SSE 요청은 연결이 끊길 때 한 건으로 기록되어 기록된 시간이 지연이 아니라 연결 유지 시간이다. 버킷을 그대로 두면 거의 모두 {@code +Inf}
 * 로 들어가 시계열만 늘어난다. 요청 수·합계·최댓값은 그대로 남긴다.
 *
 * <p>히스토그램을 아예 끄지는 않는다. Prometheus 는 이름이 같은 지표가 모두 같은 형식이어야 해서, 이 uri 만 Summary 가 되면
 * {@code /actuator/prometheus} 출력 전체가 실패한다. 그래서 SSE 요청도 {@code +Inf} 버킷에는 남으므로, 백분위를 구하는 쿼리는 이
 * uri 를 걸러야 한다.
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
                Double maximumExpectedValue = config.getMaximumExpectedValueAsDouble();
                if (!isDashboardStream(id) || maximumExpectedValue == null) {
                    return config;
                }
                // 최소·최대 기대값이 같으면 그 값 하나만 버킷 경계로 남는다. 다른 uri 의 가장 큰 버킷과 경계가 같아 함께 집계해도 어긋나지 않는다
                return DistributionStatisticConfig.builder()
                        .minimumExpectedValue(maximumExpectedValue)
                        .build()
                        .merge(config);
            }
        };
    }

    private static boolean isDashboardStream(Meter.Id id) {
        return HTTP_SERVER_REQUESTS.equals(id.getName()) && STREAM_URI.equals(id.getTag(URI_TAG));
    }
}
