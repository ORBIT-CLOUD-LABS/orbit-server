package com.orbit.server.global.logging;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 컨트롤러가 정해지면 MDC 의 경로를 라우트 패턴({@code /api/v1/vehicles/{vehicleId}/check-in})으로 바꾼다.
 *
 * <p>원본 경로 대신 패턴을 남겨 경로 변수에 든 차량 식별자가 로그에 찍히지 않게 한다. MDC 는 {@link RequestLogContextFilter} 가
 * 요청이 끝날 때 지운다.
 */
public class RoutePatternLogInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String pattern) {
            MDC.put(RequestLogContextFilter.PATH, pattern);
        }
        return true;
    }
}
