package com.orbit.server.global.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("도메인 값 검증 실패는 400 INVALID_INPUT 으로 응답한다")
    void respondsBadRequestForInvalidValue() throws Exception {
        mockMvc.perform(get("/invalid-value"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
    }

    @Test
    @DisplayName("오류는 공통 응답 형식으로 응답한다: isSuccess 는 false, data·error 는 null")
    void respondsInCommonFormat() throws Exception {
        mockMvc.perform(get("/invalid-value"))
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()))
                .andExpect(jsonPath("$.message").value(CommonErrorCode.INVALID_INPUT.getMessage()))
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(jsonPath("$.error").isEmpty());
    }

    @Test
    @DisplayName("IllegalArgumentException 은 서버 오류가 가려지지 않도록 500 으로 응답한다")
    void respondsInternalServerErrorForIllegalArgument() throws Exception {
        mockMvc.perform(get("/illegal-argument"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INTERNAL_SERVER_ERROR.getCode()));
    }

    @Test
    @DisplayName("ORIGIN-REQ-001: 업로드 크기 제한을 넘으면 413 CONTENT_TOO_LARGE 로 응답한다")
    void respondsContentTooLargeForMaxUploadSizeExceeded() throws Exception {
        mockMvc.perform(get("/max-upload-size-exceeded"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.CONTENT_TOO_LARGE.getCode()));
    }

    @Test
    @DisplayName("#227: 클라이언트가 끊은 비동기 요청은 응답을 쓰지 않고 서버 오류 로그를 남기지 않는다")
    void ignoresDisconnectedClient(CapturedOutput output) throws Exception {
        mockMvc.perform(get("/disconnected-client")).andExpect(content().string(""));

        assertThat(output.getOut()).doesNotContain("예상하지 못한 서버 오류");
    }

    @RestController
    static class ThrowingController {

        @GetMapping("/disconnected-client")
        void throwAsyncRequestNotUsable() throws AsyncRequestNotUsableException {
            throw new AsyncRequestNotUsableException("Servlet container error notification for disconnected client");
        }

        @GetMapping("/max-upload-size-exceeded")
        void throwMaxUploadSizeExceeded() {
            throw new MaxUploadSizeExceededException(1024);
        }

        @GetMapping("/invalid-value")
        void throwInvalidValue() {
            throw new InvalidValueException("값이 올바르지 않습니다.");
        }

        @GetMapping("/illegal-argument")
        void throwIllegalArgument() {
            throw new IllegalArgumentException("서버 내부 오류");
        }
    }
}
