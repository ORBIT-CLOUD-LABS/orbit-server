package com.orbit.server.domain.cdn.controller;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import com.orbit.server.domain.cdn.service.CdnPurgeService;
import com.orbit.server.global.error.CommonErrorCode;
import com.orbit.server.global.error.GlobalExceptionHandler;
import com.orbit.server.global.response.SuccessCode;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 요청·응답 형식만 본다. Edge 토큰 인증은 SecurityConfigTest 가 실제 필터 체인으로 확인한다. */
class CdnPurgeControllerTest {

    private static final String URL = "/api/v1/internal/cdn/purges";

    private CdnPurgeService cdnPurgeService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        cdnPurgeService = mock(CdnPurgeService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CdnPurgeController(cdnPurgeService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("#269: 위치 뒤의 경로와 마지막 위치를 공통 응답 형식으로 200 응답한다")
    void respondsPurges() throws Exception {
        given(cdnPurgeService.getPurges(30L))
                .willReturn(new CdnPurges(
                        32L, List.of("/firmware/model-a/1.0.0/firmware.bin", "/firmware/model-a/1.1.0/firmware.bin")));

        mockMvc.perform(get(URL).param("after", "30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.lastId").value(32))
                .andExpect(jsonPath("$.data.paths.length()").value(2))
                .andExpect(jsonPath("$.data.paths[0]").value("/firmware/model-a/1.0.0/firmware.bin"))
                .andExpect(jsonPath("$.data.paths[1]").value("/firmware/model-a/1.1.0/firmware.bin"));
    }

    @Test
    @DisplayName("#269: 위치 없이 부르면 빈 목록과 최신 위치로 응답한다")
    void respondsLatestPositionWithoutAfter() throws Exception {
        given(cdnPurgeService.getPurges(null)).willReturn(new CdnPurges(32L, List.of()));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastId").value(32))
                .andExpect(jsonPath("$.data.paths").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "abc"})
    @DisplayName("#269: 위치가 음수이거나 숫자가 아니면 400 INVALID_INPUT 으로 응답한다")
    void rejectsInvalidAfter(String after) throws Exception {
        mockMvc.perform(get(URL).param("after", after))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));
    }
}
