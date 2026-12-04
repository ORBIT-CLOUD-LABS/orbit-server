package com.orbit.server.domain.monitoring.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orbit.server.domain.campaign.dto.result.AutoPromotionProgressDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignChangeDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutProgress;
import com.orbit.server.domain.campaign.dto.result.StageProgress;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.monitoring.dto.projection.CampaignResultCount;
import com.orbit.server.domain.monitoring.dto.result.CampaignResultCounts;
import com.orbit.server.domain.monitoring.dto.result.CampaignStats;
import com.orbit.server.domain.monitoring.service.CampaignStatsService;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.GlobalExceptionHandler;
import com.orbit.server.global.response.SuccessCode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CampaignStatsControllerTest {

    private static final String URL = "/api/v1/admin/campaigns/{campaignId}/stats";

    private CampaignStatsService campaignStatsService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        campaignStatsService = mock(CampaignStatsService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CampaignStatsController(campaignStatsService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("캠페인 진행 현황: 대상·성공·실패(사유별)·진행 중 차량 수를 200 으로 응답한다")
    void respondsStats() throws Exception {
        CampaignResultCounts results = new CampaignResultCounts(List.of(
                new CampaignResultCount("SUCCEEDED", null, 80),
                new CampaignResultCount("FAILED", "DOWNLOAD_FAILED", 2),
                new CampaignResultCount("FAILED", "SIGNATURE_INVALID", 1),
                new CampaignResultCount("FAILED", "INSTALL_FAILED", 2)));
        given(campaignStatsService.getStats(7L)).willReturn(CampaignStats.of(7L, results, 15, null));

        mockMvc.perform(get(URL, 7L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.campaignId").value(7))
                .andExpect(jsonPath("$.data.targetVehicles").value(100))
                .andExpect(jsonPath("$.data.succeeded").value(80))
                .andExpect(jsonPath("$.data.failed").value(5))
                .andExpect(jsonPath("$.data.failureReasons.DOWNLOAD_FAILED").value(2))
                .andExpect(jsonPath("$.data.failureReasons.HASH_MISMATCH").value(0))
                .andExpect(jsonPath("$.data.failureReasons.SIGNATURE_INVALID").value(1))
                .andExpect(jsonPath("$.data.failureReasons.DOWNGRADE_REJECTED").value(0))
                .andExpect(jsonPath("$.data.failureReasons.INSTALL_FAILED").value(2))
                .andExpect(jsonPath("$.data.inProgress").value(15))
                .andExpect(jsonPath("$.data.rollout").value(nullValue()));
    }

    @Test
    @DisplayName("#192: 카나리 캠페인은 단계별 진행 현황, 자동 승격 충족 정도, 마지막 변경 사유를 함께 응답한다")
    void respondsRolloutStats() throws Exception {
        CampaignRolloutProgress rollout = new CampaignRolloutProgress(
                "PAUSED",
                2,
                Instant.parse("2026-10-01T01:00:00Z"),
                List.of(new StageProgress(1, 5, 48, 1, 1), new StageProgress(2, 30, 10, 2, 238)),
                700,
                new AutoPromotionProgressDetail(83.3, 95, false, 12, 100, false, 30, 60, false, false),
                new CampaignChangeDetail("PAUSED", "AUTO", Instant.parse("2026-10-01T01:30:00Z"), 10, 2));
        given(campaignStatsService.getStats(7L))
                .willReturn(CampaignStats.of(7L, new CampaignResultCounts(List.of()), 939, rollout));

        mockMvc.perform(get(URL, 7L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rollout.status").value("PAUSED"))
                .andExpect(jsonPath("$.data.rollout.currentStage").value(2))
                .andExpect(jsonPath("$.data.rollout.stageStartedAt").value("2026-10-01T01:00:00Z"))
                .andExpect(jsonPath("$.data.rollout.stages.length()").value(2))
                .andExpect(jsonPath("$.data.rollout.stages[1].stage").value(2))
                .andExpect(
                        jsonPath("$.data.rollout.stages[1].cumulativePercent").value(30))
                .andExpect(jsonPath("$.data.rollout.stages[1].targetVehicles").value(250))
                .andExpect(jsonPath("$.data.rollout.stages[1].succeeded").value(10))
                .andExpect(jsonPath("$.data.rollout.stages[1].failed").value(2))
                .andExpect(jsonPath("$.data.rollout.stages[1].inProgress").value(238))
                .andExpect(jsonPath("$.data.rollout.waiting").value(700))
                .andExpect(jsonPath("$.data.rollout.autoPromotion.successRate").value(83.3))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.minSuccessRate").value(95))
                .andExpect(jsonPath("$.data.rollout.autoPromotion.reportCount").value(12))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.minReportCount").value(100))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.elapsedMinutes").value(30))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.minWaitMinutes").value(60))
                .andExpect(jsonPath("$.data.rollout.autoPromotion.satisfied").value(false))
                .andExpect(jsonPath("$.data.rollout.lastChange.action").value("PAUSED"))
                .andExpect(jsonPath("$.data.rollout.lastChange.trigger").value("AUTO"))
                .andExpect(jsonPath("$.data.rollout.lastChange.changedAt").value("2026-10-01T01:30:00Z"))
                .andExpect(jsonPath("$.data.rollout.lastChange.successCount").value(10))
                .andExpect(jsonPath("$.data.rollout.lastChange.failureCount").value(2));
    }

    @Test
    @DisplayName("캠페인 진행 현황: 캠페인이 없으면 404 CAMPAIGN_NOT_FOUND")
    void respondsNotFound() throws Exception {
        given(campaignStatsService.getStats(7L)).willThrow(new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));

        mockMvc.perform(get(URL, 7L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.CAMPAIGN_NOT_FOUND.getCode()));
    }
}
