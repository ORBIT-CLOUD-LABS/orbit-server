package com.orbit.server.global.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청 하나에서 남긴 로그를 묶어 볼 수 있도록 요청 ID·메서드·경로를 MDC 에 넣는다. 로그 패턴이 이 값을 줄마다 출력한다.
 *
 * <p>경로는 컨트롤러가 정해진 뒤 {@link RoutePatternLogInterceptor} 가 라우트 패턴으로 채운다. 원본 경로에는 차량 식별자가 들어가므로
 * 남기지 않고, 그 전까지는 {@value #UNROUTED_PATH} 로 둔다.
 *
 * <p>요청 ID 는 앞단 프록시가 보낸 {@code X-Request-Id} 를 이어 쓰고, 없거나 형식이 틀리면 새로 만든다. 응답 헤더로도 돌려줘
 * 클라이언트·Ingress 로그와 맞춰 볼 수 있게 한다.
 */
@Component
// 인증 실패 같은 보안 필터의 로그에도 요청 ID 가 붙도록 Spring Security 필터 체인(-100)보다 먼저 돈다.
// 가장 앞은 Spring Boot 의 문자 인코딩 필터 자리라 순서가 겹치지 않게 그 다음에 둔다
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLogContextFilter extends OncePerRequestFilter {

    // MDC 키 이름은 application.yml 의 logging.pattern.correlation 과 맞춘다
    static final String REQUEST_ID_HEADER = "X-Request-Id";
    static final String REQUEST_ID = "requestId";
    static final String METHOD = "method";
    static final String PATH = "path";
    static final String UNROUTED_PATH = "-";

    // 외부에서 온 값이 그대로 로그 줄에 찍히므로 줄바꿈 등으로 로그를 위조하지 못하게 형식과 길이를 제한한다
    private static final Pattern VALID_REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId =
                findRequestId(request).orElseGet(() -> UUID.randomUUID().toString());
        response.setHeader(REQUEST_ID_HEADER, requestId);
        MDC.put(REQUEST_ID, requestId);
        MDC.put(METHOD, request.getMethod());
        MDC.put(PATH, UNROUTED_PATH);
        try {
            chain.doFilter(request, response);
        } finally {
            // 요청 스레드는 풀로 돌아가 다른 요청을 처리하므로 남은 값이 다음 요청 로그에 섞이지 않게 지운다
            MDC.remove(REQUEST_ID);
            MDC.remove(METHOD);
            MDC.remove(PATH);
        }
    }

    private Optional<String> findRequestId(HttpServletRequest request) {
        return Optional.ofNullable(request.getHeader(REQUEST_ID_HEADER))
                .filter(id -> VALID_REQUEST_ID.matcher(id).matches());
    }
}
