package com.orbit.server.domain.campaign.controller;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orbit.server.domain.campaign.dto.result.CdnBlocklist;
import com.orbit.server.domain.campaign.service.CdnBlocklistService;
import com.orbit.server.global.error.GlobalExceptionHandler;
import com.orbit.server.global.response.SuccessCode;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 응답 형식만 본다. Edge 토큰 인증은 SecurityConfigTest 가 실제 필터 체인으로 확인한다. */
class CdnBlocklistControllerTest {

    private static final String URL = "/api/v1/internal/cdn/blocklist";

    private CdnBlocklistService cdnBlocklistService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        cdnBlocklistService = mock(CdnBlocklistService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CdnBlocklistController(cdnBlocklistService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("#209: 차단 경로와 version 을 공통 응답 형식으로 200 응답한다")
    void respondsBlocklist() throws Exception {
        given(cdnBlocklistService.getBlocklist())
                .willReturn(new CdnBlocklist(
                        1_764_900_000_000L,
                        List.of("/firmware/model-a/1.1.0/firmware.bin", "/firmware/model-a/1.0.0/firmware.bin")));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.version").value(1_764_900_000_000L))
                .andExpect(jsonPath("$.data.blockedPaths.length()").value(2))
                .andExpect(jsonPath("$.data.blockedPaths[0]").value("/firmware/model-a/1.1.0/firmware.bin"))
                .andExpect(jsonPath("$.data.blockedPaths[1]").value("/firmware/model-a/1.0.0/firmware.bin"));
    }

    @Test
    @DisplayName("#209: 막을 파일이 없으면 빈 목록으로 응답한다")
    void respondsEmptyBlocklist() throws Exception {
        given(cdnBlocklistService.getBlocklist()).willReturn(new CdnBlocklist(0L, List.of()));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.blockedPaths").isEmpty());
    }
}
