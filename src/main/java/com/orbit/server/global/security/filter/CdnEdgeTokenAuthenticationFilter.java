package com.orbit.server.global.security.filter;

import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.security.AuthErrorCode;
import com.orbit.server.global.security.config.CdnEdgeProperties;
import com.orbit.server.global.security.handler.SecurityErrorResponder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CDN Edge 전용 내부 API 요청의 {@code X-Cdn-Token} 이 설정한 Edge 토큰과 같으면 요청을 Edge 로 인증한다. (#209)
 *
 * <p>Edge 내부 경로에만 동작한다. 토큰이 없거나 다르면 다음 필터로 넘기지 않고 {@code 401 UNAUTHORIZED} 로 바로 응답한다. 요구사항
 * (api-spec §4.8)이 이 코드를 정했고, 인가 단계로 넘기면 공통 코드(AUTHENTICATION_REQUIRED)로 바뀌기 때문이다.
 *
 * <p>관리자·차량과 달리 {@code Authorization} 이 아닌 전용 헤더를 쓴다. Edge 는 관리자·차량 토큰을 다루지 않으므로 같은 헤더를 나눠 쓸
 * 이유가 없고, 헤더가 다르면 다른 토큰이 잘못 와도 이 경로에서 인증될 수 없다.
 */
public class CdnEdgeTokenAuthenticationFilter extends OncePerRequestFilter {

    public static final String CDN_EDGE_ROLE = "CDN_EDGE";
    public static final String TOKEN_HEADER = "X-Cdn-Token";

    private static final String CDN_EDGE_PRINCIPAL = "cdn-edge";

    private final RequestMatcher internalPath;
    private final byte[] cdnEdgeToken;
    private final SecurityErrorResponder errorResponder;

    /**
     * @param internalPath Edge 전용 내부 경로. 경로별 인증 규칙을 한 곳에서 관리하도록 보안 설정이 정해 넘긴다
     * @param properties Edge 토큰 설정
     * @param errorResponder 전역 예외 처리기로 오류 응답을 위임하는 응답기
     */
    public CdnEdgeTokenAuthenticationFilter(
            RequestMatcher internalPath, CdnEdgeProperties properties, SecurityErrorResponder errorResponder) {
        this.internalPath = internalPath;
        this.cdnEdgeToken = properties.token().getBytes(StandardCharsets.UTF_8);
        this.errorResponder = errorResponder;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !internalPath.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(TOKEN_HEADER);
        if (presented == null || !isCdnEdgeToken(presented)) {
            errorResponder.respond(request, response, new BusinessException(AuthErrorCode.UNAUTHORIZED));
            return;
        }
        RoleAuthentication.establish(CDN_EDGE_PRINCIPAL, CDN_EDGE_ROLE);
        chain.doFilter(request, response);
    }

    // 응답 시간 차이로 토큰을 한 글자씩 맞혀 볼 수 없도록 일치하는 길이와 상관없이 같은 시간에 비교한다
    private boolean isCdnEdgeToken(String presented) {
        return MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8), cdnEdgeToken);
    }
}
