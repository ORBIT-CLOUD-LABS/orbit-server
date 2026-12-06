package com.orbit.server.global.security.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.security.AuthErrorCode;
import com.orbit.server.global.security.config.CdnEdgeProperties;
import com.orbit.server.global.security.handler.SecurityErrorResponder;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

class CdnEdgeTokenAuthenticationFilterTest {

    private static final String CDN_EDGE_TOKEN = "test-cdn-edge-token";
    private static final String INTERNAL_PATH = "/api/v1/internal/cdn/blocklist";
    private static final String OTHER_PATH = "/api/v1/admin/artifacts";

    private final HandlerExceptionResolver exceptionResolver = mock(HandlerExceptionResolver.class);
    private final CdnEdgeTokenAuthenticationFilter filter = new CdnEdgeTokenAuthenticationFilter(
            PathPatternRequestMatcher.withDefaults().matcher("/api/v1/internal/cdn/**"),
            new CdnEdgeProperties(CDN_EDGE_TOKEN),
            new SecurityErrorResponder(exceptionResolver));

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("#209: Edge 토큰이 맞으면 Edge 권한으로 인증하고 다음 필터로 넘긴다")
    void authenticatesValidToken() throws Exception {
        MockFilterChain chain = doFilter(internalRequest(CDN_EDGE_TOKEN));

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_" + CdnEdgeTokenAuthenticationFilter.CDN_EDGE_ROLE);
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(exceptionResolver);
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrong-token", "", "Bearer " + CDN_EDGE_TOKEN, CDN_EDGE_TOKEN + " "})
    @DisplayName("#209: Edge 토큰이 다르면 UNAUTHORIZED 로 응답하고 다음 필터로 넘기지 않는다")
    void rejectsInvalidToken(String token) throws Exception {
        MockHttpServletRequest request = internalRequest(token);

        MockFilterChain chain = doFilter(request);

        assertRejected(request, chain);
    }

    @Test
    @DisplayName("#209: Edge 토큰 헤더가 없으면 UNAUTHORIZED 로 응답하고 다음 필터로 넘기지 않는다")
    void rejectsMissingToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", INTERNAL_PATH);

        MockFilterChain chain = doFilter(request);

        assertRejected(request, chain);
    }

    @Test
    @DisplayName("#209: Authorization 헤더로 보낸 Edge 토큰은 받지 않는다")
    void rejectsTokenInAuthorizationHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", INTERNAL_PATH);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + CDN_EDGE_TOKEN);

        MockFilterChain chain = doFilter(request);

        assertRejected(request, chain);
    }

    @Test
    @DisplayName("#209: Edge 내부 경로가 아니면 Edge 토큰을 검사하지 않고 다음 필터로 넘긴다")
    void skipsOtherPaths() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", OTHER_PATH);
        request.addHeader(CdnEdgeTokenAuthenticationFilter.TOKEN_HEADER, CDN_EDGE_TOKEN);

        MockFilterChain chain = doFilter(request);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(exceptionResolver);
    }

    @Test
    @DisplayName("#209: 인증 정보에 Edge 토큰 원문을 담지 않는다")
    void doesNotKeepToken() throws Exception {
        doFilter(internalRequest(CDN_EDGE_TOKEN));

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.getCredentials()).isNull();
        assertThat(authentication.toString()).doesNotContain(CDN_EDGE_TOKEN);
    }

    private void assertRejected(MockHttpServletRequest request, MockFilterChain chain) {
        ArgumentCaptor<Exception> exception = ArgumentCaptor.forClass(Exception.class);
        verify(exceptionResolver)
                .resolveException(eq(request), any(HttpServletResponse.class), isNull(), exception.capture());
        assertThat(exception.getValue())
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(AuthErrorCode.UNAUTHORIZED));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNull();
    }

    private MockHttpServletRequest internalRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", INTERNAL_PATH);
        request.addHeader(CdnEdgeTokenAuthenticationFilter.TOKEN_HEADER, token);
        return request;
    }

    private MockFilterChain doFilter(MockHttpServletRequest request) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return chain;
    }
}
