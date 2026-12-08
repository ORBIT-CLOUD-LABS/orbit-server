package com.orbit.server.global.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestLogContextFilterTest {

    private final RequestLogContextFilter filter = new RequestLogContextFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("요청을 처리하는 동안 요청 ID·메서드를 MDC 에 넣고, 원본 경로 대신 라우트 전 표시를 넣는다")
    void putsRequestContextWhileHandling() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/campaigns");
        request.addHeader(RequestLogContextFilter.REQUEST_ID_HEADER, "abc-123");
        Map<String, String> captured = new HashMap<>();

        // when
        filter.doFilter(
                request, new MockHttpServletResponse(), (req, res) -> captured.putAll(MDC.getCopyOfContextMap()));

        // then
        assertThat(captured)
                .containsEntry(RequestLogContextFilter.REQUEST_ID, "abc-123")
                .containsEntry(RequestLogContextFilter.METHOD, "POST")
                .containsEntry(RequestLogContextFilter.PATH, RequestLogContextFilter.UNROUTED_PATH);
    }

    @Test
    @DisplayName("받은 요청 ID 를 응답 헤더로 돌려준다")
    void returnsReceivedRequestId() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestLogContextFilter.REQUEST_ID_HEADER, "abc-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        filter.doFilter(request, response, (req, res) -> {});

        // then
        assertThat(response.getHeader(RequestLogContextFilter.REQUEST_ID_HEADER))
                .isEqualTo("abc-123");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "abc\n2026-12-08 ERROR 위조",
                "a b",
                "01234567890123456789012345678901234567890123456789012345678901234"
            })
    @DisplayName("요청 ID 가 비었거나 허용하지 않는 문자가 있거나 64자를 넘으면 새로 만든다")
    void replacesInvalidRequestId(String requestId) throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestLogContextFilter.REQUEST_ID_HEADER, requestId);
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        filter.doFilter(request, response, (req, res) -> {});

        // then
        assertThat(response.getHeader(RequestLogContextFilter.REQUEST_ID_HEADER))
                .isNotEqualTo(requestId)
                .matches("[0-9a-f-]{36}");
    }

    @Test
    @DisplayName("요청 ID 가 없으면 새로 만든다")
    void createsRequestIdWhenMissing() throws Exception {
        // given
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        filter.doFilter(new MockHttpServletRequest(), response, (req, res) -> {});

        // then
        assertThat(response.getHeader(RequestLogContextFilter.REQUEST_ID_HEADER))
                .matches("[0-9a-f-]{36}");
    }

    @Test
    @DisplayName("요청 처리가 예외로 끝나도 MDC 를 비운다")
    void clearsMdcAfterFailure() {
        // given
        FilterChain failingChain = (req, res) -> {
            throw new ServletException("실패");
        };

        // when
        assertThatThrownBy(() ->
                        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), failingChain))
                .isInstanceOf(ServletException.class);

        // then
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }
}
