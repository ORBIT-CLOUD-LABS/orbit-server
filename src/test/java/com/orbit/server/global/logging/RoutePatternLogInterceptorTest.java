package com.orbit.server.global.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

class RoutePatternLogInterceptorTest {

    private final RoutePatternLogInterceptor interceptor = new RoutePatternLogInterceptor();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("매칭된 라우트 패턴을 경로로 남겨 경로 변수 값이 로그에 찍히지 않게 한다")
    void putsRoutePattern() {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/vehicles/VIN0001/check-in");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/v1/vehicles/{vehicleId}/check-in");
        MDC.put(RequestLogContextFilter.PATH, RequestLogContextFilter.UNROUTED_PATH);

        // when
        boolean proceeds = interceptor.preHandle(request, new MockHttpServletResponse(), new Object());

        // then
        assertThat(proceeds).isTrue();
        assertThat(MDC.get(RequestLogContextFilter.PATH)).isEqualTo("/api/v1/vehicles/{vehicleId}/check-in");
    }

    @Test
    @DisplayName("라우트 패턴이 없으면 경로를 바꾸지 않는다")
    void keepsPathWithoutPattern() {
        // given
        MDC.put(RequestLogContextFilter.PATH, RequestLogContextFilter.UNROUTED_PATH);

        // when
        interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), new Object());

        // then
        assertThat(MDC.get(RequestLogContextFilter.PATH)).isEqualTo(RequestLogContextFilter.UNROUTED_PATH);
    }
}
