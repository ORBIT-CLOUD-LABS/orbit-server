package com.orbit.server.domain.campaign.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.TargetRelease;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPromotionMode;
import com.orbit.server.domain.campaign.domain.rollout.RolloutSelectionMethod;
import com.orbit.server.domain.campaign.dto.command.ChangeRolloutPolicyCommand;
import com.orbit.server.domain.campaign.dto.command.RegisterCampaignCommand;
import com.orbit.server.domain.campaign.dto.condition.CampaignFilter;
import com.orbit.server.domain.campaign.dto.projection.CampaignSummary;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignListItem;
import com.orbit.server.domain.campaign.dto.result.CampaignRolloutDetail;
import com.orbit.server.domain.campaign.dto.result.CampaignTargetDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.service.CampaignDeletionService;
import com.orbit.server.domain.campaign.service.CampaignDetailService;
import com.orbit.server.domain.campaign.service.CampaignListService;
import com.orbit.server.domain.campaign.service.CampaignRegistrationService;
import com.orbit.server.domain.campaign.service.CampaignStatusChangeService;
import com.orbit.server.domain.campaign.service.RolloutAudienceCounter;
import com.orbit.server.domain.campaign.service.RolloutPolicyChangeService;
import com.orbit.server.domain.campaign.service.RolloutPromotionService;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.CommonErrorCode;
import com.orbit.server.global.error.GlobalExceptionHandler;
import com.orbit.server.global.response.SuccessCode;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CampaignAdminControllerTest {

    private static final String URL = "/api/v1/admin/campaigns";
    private static final String START_AT = "2026-10-01T00:00:00Z";
    private static final String END_AT = "2026-10-02T00:00:00Z";
    private static final String CREATED_AT = "2026-09-30T07:00:00.123Z";
    private static final String TARGET = """
            {"model": "model-a", "hwVersions": ["hw-1"], "regions": ["KR"], "factories": ["factory-1"],
             "currentVersionMin": "1.0.0", "currentVersionMax": "1.0.9"}""";

    private CampaignRegistrationService campaignRegistrationService;
    private CampaignListService campaignListService;
    private CampaignDetailService campaignDetailService;
    private CampaignStatusChangeService campaignStatusChangeService;
    private RolloutPromotionService rolloutPromotionService;
    private RolloutPolicyChangeService rolloutPolicyChangeService;
    private CampaignDeletionService campaignDeletionService;
    private RolloutAudienceCounter rolloutAudienceCounter;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        campaignRegistrationService = mock(CampaignRegistrationService.class);
        campaignListService = mock(CampaignListService.class);
        campaignDetailService = mock(CampaignDetailService.class);
        campaignStatusChangeService = mock(CampaignStatusChangeService.class);
        rolloutPromotionService = mock(RolloutPromotionService.class);
        rolloutPolicyChangeService = mock(RolloutPolicyChangeService.class);
        campaignDeletionService = mock(CampaignDeletionService.class);
        rolloutAudienceCounter = mock(RolloutAudienceCounter.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CampaignAdminController(
                        campaignRegistrationService,
                        campaignListService,
                        campaignDetailService,
                        campaignStatusChangeService,
                        rolloutPromotionService,
                        rolloutPolicyChangeService,
                        campaignDeletionService,
                        rolloutAudienceCounter))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("캠페인 목록: 캠페인과 목표 버전을 200 으로 응답한다")
    void respondsCampaigns() throws Exception {
        CampaignSummary campaign = new CampaignSummary(
                1L,
                10L,
                "campaign",
                "model-a",
                CampaignStatus.ACTIVE,
                Instant.parse(START_AT),
                Instant.parse(END_AT),
                Instant.parse(CREATED_AT));
        given(campaignListService.findAll(any())).willReturn(List.of(new CampaignListItem(campaign, "1.0.1")));

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.campaigns.length()").value(1))
                .andExpect(jsonPath("$.data.campaigns[0].campaignId").value(1))
                .andExpect(jsonPath("$.data.campaigns[0].name").value("campaign"))
                .andExpect(jsonPath("$.data.campaigns[0].model").value("model-a"))
                .andExpect(jsonPath("$.data.campaigns[0].targetVersion").value("1.0.1"))
                .andExpect(jsonPath("$.data.campaigns[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.campaigns[0].startAt").value(START_AT))
                .andExpect(jsonPath("$.data.campaigns[0].endAt").value(END_AT))
                .andExpect(jsonPath("$.data.campaigns[0].createdAt").value(CREATED_AT));
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "NULL",
            value = {"NULL, NULL", "INACTIVE, NULL", "PAUSED, NULL", "NULL, model-a", "ACTIVE, model-a"})
    @DisplayName("캠페인 목록: 상태·차종 필터 조합을 그대로 넘긴다")
    void passesFilter(CampaignStatus status, String model) throws Exception {
        given(campaignListService.findAll(any())).willReturn(List.of());
        MockHttpServletRequestBuilder request = get(URL);
        if (status != null) {
            request.param("status", status.name());
        }
        if (model != null) {
            request.param("model", model);
        }

        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.campaigns").isEmpty());

        verify(campaignListService).findAll(new CampaignFilter(status, model));
    }

    @Test
    @DisplayName("캠페인 목록: 정의되지 않은 상태로 필터링하면 400 INVALID_INPUT 이고 조회하지 않는다")
    void rejectsUnknownStatus() throws Exception {
        mockMvc.perform(get(URL).param("status", "DELETED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignListService, never()).findAll(any());
    }

    @Test
    @DisplayName("캠페인 상세: 대상 조건·기간·상태·목표 버전을 200 으로 응답한다")
    void respondsCampaignDetail() throws Exception {
        CampaignTargetDetail target = new CampaignTargetDetail(
                "model-a", List.of("hw-1", "hw-2"), List.of("KR"), List.of("factory-1"), "1.0.0", null);
        given(campaignDetailService.getById(1L))
                .willReturn(new CampaignDetail(
                        1L,
                        "campaign",
                        10L,
                        "1.1.0",
                        target,
                        CampaignStatus.ACTIVE,
                        Instant.parse(START_AT),
                        Instant.parse(END_AT),
                        Instant.parse(CREATED_AT),
                        null));

        mockMvc.perform(get(URL + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.campaignId").value(1))
                .andExpect(jsonPath("$.data.name").value("campaign"))
                .andExpect(jsonPath("$.data.artifactId").value(10))
                .andExpect(jsonPath("$.data.targetVersion").value("1.1.0"))
                .andExpect(jsonPath("$.data.target.model").value("model-a"))
                .andExpect(jsonPath("$.data.target.hwVersions[0]").value("hw-1"))
                .andExpect(jsonPath("$.data.target.hwVersions[1]").value("hw-2"))
                .andExpect(jsonPath("$.data.target.regions[0]").value("KR"))
                .andExpect(jsonPath("$.data.target.factories[0]").value("factory-1"))
                .andExpect(jsonPath("$.data.target.currentVersionMin").value("1.0.0"))
                .andExpect(jsonPath("$.data.target.currentVersionMax").doesNotExist())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.startAt").value(START_AT))
                .andExpect(jsonPath("$.data.endAt").value(END_AT))
                .andExpect(jsonPath("$.data.createdAt").value(CREATED_AT))
                .andExpect(jsonPath("$.data.rollout").doesNotExist());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 캠페인 상세에 카나리 정책과 현재 단계를 응답한다")
    void respondsCampaignDetailWithRollout() throws Exception {
        CampaignRolloutDetail rollout = new CampaignRolloutDetail(
                RolloutSelectionMethod.REGION_PRIORITY,
                List.of("KR"),
                List.of(5, 30, 100),
                RolloutPromotionMode.AUTO,
                new AutoPromotionCondition(95, 10, 60),
                new AutoHaltCondition(5, 20),
                2,
                Instant.parse(START_AT));
        given(campaignDetailService.getById(1L))
                .willReturn(new CampaignDetail(
                        1L,
                        "campaign",
                        10L,
                        "1.1.0",
                        new CampaignTargetDetail("model-a", List.of(), List.of(), List.of(), null, null),
                        CampaignStatus.ACTIVE,
                        Instant.parse(START_AT),
                        Instant.parse(END_AT),
                        Instant.parse(CREATED_AT),
                        rollout));

        mockMvc.perform(get(URL + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rollout.selection").value("REGION_PRIORITY"))
                .andExpect(jsonPath("$.data.rollout.priorityValues[0]").value("KR"))
                .andExpect(jsonPath("$.data.rollout.stages[1]").value(30))
                .andExpect(jsonPath("$.data.rollout.promotion").value("AUTO"))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.minSuccessRate").value(95))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.minReportCount").value(10))
                .andExpect(
                        jsonPath("$.data.rollout.autoPromotion.minWaitMinutes").value(60))
                .andExpect(jsonPath("$.data.rollout.autoHalt.maxFailureRate").value(5))
                .andExpect(jsonPath("$.data.rollout.autoHalt.minReportCount").value(20))
                .andExpect(jsonPath("$.data.rollout.currentStage").value(2))
                .andExpect(jsonPath("$.data.rollout.stageStartedAt").value(START_AT));
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책 선택지와 값 범위·기본값을 200 으로 응답한다")
    void respondsRolloutOptions() throws Exception {
        mockMvc.perform(get(URL + "/rollout-options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selections.length()").value(3))
                .andExpect(jsonPath("$.data.selections[0]").value("RATIO"))
                .andExpect(jsonPath("$.data.promotions[1]").value("AUTO"))
                .andExpect(jsonPath("$.data.stageCount.min").value(3))
                .andExpect(jsonPath("$.data.stageCount.max").value(5))
                .andExpect(jsonPath("$.data.stagePercent.max").value(100))
                .andExpect(jsonPath("$.data.defaultStages[0].stages[2]").value(100))
                .andExpect(jsonPath("$.data.defaultPromotion").value("MANUAL"))
                .andExpect(jsonPath("$.data.autoPromotion.minSuccessRate.defaultValue")
                        .value(95))
                .andExpect(jsonPath("$.data.autoPromotion.minReportCount.max").doesNotExist())
                .andExpect(jsonPath("$.data.autoHalt.maxFailureRate.max").value(99));
    }

    @Test
    @DisplayName("#277: 대상 차량 수 조회는 차종과 대상 조건으로 센 수를 200 으로 응답한다")
    void respondsTargetVehicleCount() throws Exception {
        CampaignTarget target =
                new CampaignTarget("model-a", Set.of("hw-1", "hw-2"), Set.of("KR"), Set.of("factory-1"));
        given(rolloutAudienceCounter.countTargets(target)).willReturn(3L);

        mockMvc.perform(get(URL + "/target-vehicle-count")
                        .param("model", "model-a")
                        .param("hwVersions", "hw-1", "hw-2")
                        .param("regions", "KR")
                        .param("factories", "factory-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.vehicleCount").value(3));
    }

    @Test
    @DisplayName("#277: 대상 차량 수 조회는 대상 조건이 없으면 차종 전체를 센다")
    void countsAllTargetVehiclesOfModel() throws Exception {
        mockMvc.perform(get(URL + "/target-vehicle-count").param("model", "model-z"))
                .andExpect(status().isOk());

        verify(rolloutAudienceCounter).countTargets(new CampaignTarget("model-z", Set.of(), Set.of(), Set.of()));
    }

    @Test
    @DisplayName("#277: 대상 차량 수 조회는 등록 요청처럼 쉼표·공백이 든 값을 나누거나 자르지 않는다")
    void keepsConditionValuesAsSent() throws Exception {
        mockMvc.perform(get(URL + "/target-vehicle-count")
                        .param("model", "model-a")
                        .param("regions", "Seoul,KR")
                        .param("factories", " ulsan"))
                .andExpect(status().isOk());

        verify(rolloutAudienceCounter)
                .countTargets(new CampaignTarget("model-a", Set.of(), Set.of("Seoul,KR"), Set.of(" ulsan")));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    @DisplayName("#277: 대상 차량 수 조회는 차종이 없거나 비어 있으면 400 INVALID_INPUT 이고 세지 않는다")
    void rejectsBlankModelOfTargetVehicleCount(String model) throws Exception {
        MockHttpServletRequestBuilder request = get(URL + "/target-vehicle-count");
        if (model != null) {
            request.param("model", model);
        }

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(rolloutAudienceCounter, never()).countTargets(any());
    }

    @Test
    @DisplayName("캠페인 상세: 캠페인이 없으면 404 CAMPAIGN_NOT_FOUND 로 응답한다")
    void respondsCampaignNotFound() throws Exception {
        given(campaignDetailService.getById(1L)).willThrow(new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));

        mockMvc.perform(get(URL + "/1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.CAMPAIGN_NOT_FOUND.getCode()));
    }

    @ParameterizedTest
    @EnumSource(CampaignStatus.class)
    @DisplayName("캠페인 상태 변경: 요청한 상태로 바꾼 캠페인 상세를 200 으로 응답한다")
    void changesStatus(CampaignStatus target) throws Exception {
        given(campaignStatusChangeService.changeStatus(1L, target))
                .willReturn(new CampaignDetail(
                        1L,
                        "campaign",
                        10L,
                        "1.1.0",
                        new CampaignTargetDetail("model-a", List.of(), List.of(), List.of(), null, null),
                        target,
                        Instant.parse(START_AT),
                        Instant.parse(END_AT),
                        Instant.parse(CREATED_AT),
                        null));

        performChangeStatus("""
                        {"status": "%s"}""".formatted(target))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.campaignId").value(1))
                .andExpect(jsonPath("$.data.targetVersion").value("1.1.0"))
                .andExpect(jsonPath("$.data.status").value(target.name()));
    }

    @Test
    @DisplayName("캠페인 상태 변경: 캠페인이 없으면 404 CAMPAIGN_NOT_FOUND 로 응답한다")
    void respondsCampaignNotFoundOnChangeStatus() throws Exception {
        given(campaignStatusChangeService.changeStatus(1L, CampaignStatus.INACTIVE))
                .willThrow(new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND));

        performChangeStatus("""
                        {"status": "INACTIVE"}""")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.CAMPAIGN_NOT_FOUND.getCode()));
    }

    @Test
    @DisplayName("캠페인 상태 변경: 비활성 캠페인을 되돌리려 하면 409 CAMPAIGN_STATUS_NOT_CHANGEABLE 로 응답한다")
    void respondsStatusNotChangeable() throws Exception {
        given(campaignStatusChangeService.changeStatus(1L, CampaignStatus.ACTIVE))
                .willThrow(new BusinessException(CampaignErrorCode.CAMPAIGN_STATUS_NOT_CHANGEABLE));

        performChangeStatus("""
                        {"status": "ACTIVE"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.CAMPAIGN_STATUS_NOT_CHANGEABLE.getCode()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"status\": \"DELETED\"}", "{\"status\": null}", "{}"})
    @DisplayName("캠페인 상태 변경: 상태가 없거나 정의되지 않은 값이면 400 INVALID_INPUT 이고 바꾸지 않는다")
    void rejectsMissingOrUnknownStatus(String body) throws Exception {
        performChangeStatus(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignStatusChangeService, never()).changeStatus(any(), any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 캠페인을 등록하고 201 과 캠페인 ID 를 응답한다")
    void registersCampaign() throws Exception {
        given(campaignRegistrationService.register(any())).willReturn(1L);

        perform(body(START_AT, END_AT))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.CREATED.getCode()))
                .andExpect(jsonPath("$.data.campaignId").value(1));

        ArgumentCaptor<RegisterCampaignCommand> captor = ArgumentCaptor.forClass(RegisterCampaignCommand.class);
        verify(campaignRegistrationService).register(captor.capture());
        assertThat(captor.getValue())
                .isEqualTo(new RegisterCampaignCommand(
                        new CampaignName("campaign"),
                        1L,
                        new TargetRelease("model-a", "1.0.1"),
                        Set.of("hw-1"),
                        Set.of("KR"),
                        Set.of("factory-1"),
                        new VersionRange("1.0.0", "1.0.9"),
                        new CampaignPeriod(Instant.parse(START_AT), Instant.parse(END_AT)),
                        null));
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책을 받아 등록 명령으로 넘긴다")
    void registersCampaignWithRollout() throws Exception {
        given(campaignRegistrationService.register(any())).willReturn(1L);
        String rollout = """
                {"selection": "FACTORY_PRIORITY", "priorityValues": ["factory-1"], "stages": [5, 30, 100],
                 "promotion": "AUTO",
                 "autoPromotion": {"minSuccessRate": 95, "minReportCount": 10, "minWaitMinutes": 60},
                 "autoHalt": {"maxFailureRate": 5, "minReportCount": 20}}""";

        perform(bodyWithRollout(rollout)).andExpect(status().isCreated());

        ArgumentCaptor<RegisterCampaignCommand> captor = ArgumentCaptor.forClass(RegisterCampaignCommand.class);
        verify(campaignRegistrationService).register(captor.capture());
        RolloutPolicy policy = captor.getValue().rollout();
        assertThat(policy.getSelection().getMethod()).isEqualTo(RolloutSelectionMethod.FACTORY_PRIORITY);
        assertThat(policy.getSelection().getPriorityValues()).containsExactly("factory-1");
        assertThat(policy.getStages().getCumulativePercents()).containsExactly(5, 30, 100);
        assertThat(policy.getPromotion().getMode()).isEqualTo(RolloutPromotionMode.AUTO);
        assertThat(policy.getPromotion().getAutoCondition()).contains(new AutoPromotionCondition(95, 10, 60));
        assertThat(policy.getAutoHalt()).contains(new AutoHaltCondition(5, 20));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // 마지막 단계가 100 이 아니다
                """
                {"selection": "RATIO", "stages": [1, 10, 99], "promotion": "MANUAL"}""",
                // 지원하지 않는 선정 방식
                """
                {"selection": "VEHICLE_LIST", "stages": [1, 10, 100], "promotion": "MANUAL"}""",
                // 단계가 없다
                """
                {"selection": "RATIO", "promotion": "MANUAL"}""",
                // 자동 승격인데 조건이 없다
                """
                {"selection": "RATIO", "stages": [1, 10, 100], "promotion": "AUTO"}""",
                // 자동 승격 조건 값이 빠졌다
                """
                {"selection": "RATIO", "stages": [1, 10, 100], "promotion": "AUTO",
                 "autoPromotion": {"minSuccessRate": 95, "minReportCount": 10}}""",
                // 우선 방식인데 우선 값이 없다
                """
                {"selection": "REGION_PRIORITY", "stages": [1, 10, 100], "promotion": "MANUAL"}""",
                // 자동 중단 실패율이 범위 밖이다
                """
                {"selection": "RATIO", "stages": [1, 10, 100], "promotion": "MANUAL",
                 "autoHalt": {"maxFailureRate": 100, "minReportCount": 10}}"""
            })
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책이 규칙을 어기면 400 INVALID_INPUT 이고 등록하지 않는다")
    void rejectsInvalidRollout(String rollout) throws Exception {
        perform(bodyWithRollout(rollout))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 시작 시각이 종료 시각보다 늦거나 같으면 400 INVALID_INPUT 이고 등록하지 않는다")
    void rejectsInvalidPeriod() throws Exception {
        perform(body(END_AT, START_AT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 대상 조건이 없으면 400 INVALID_INPUT 이고 등록하지 않는다")
    void rejectsMissingTarget() throws Exception {
        String body = """
                {"name": "campaign", "artifactId": 1, "targetVersion": "1.0.1",
                 "startAt": "%s", "endAt": "%s"}""".formatted(START_AT, END_AT);

        perform(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 현재 버전 범위가 점으로 나눈 숫자 형식이 아니면 400 INVALID_INPUT 이고 등록하지 않는다")
    void rejectsNonDottedVersionRange() throws Exception {
        String body = """
                {"name": "campaign", "artifactId": 1, "targetVersion": "1.0.1",
                 "target": {"model": "model-a", "hwVersions": ["hw-1"], "regions": ["KR"],
                            "currentVersionMin": "v1.0.0"},
                 "startAt": "%s", "endAt": "%s"}""".formatted(START_AT, END_AT);

        perform(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 현재 버전 범위의 최소 버전이 최대 버전보다 크면 400 INVALID_INPUT 이고 등록하지 않는다")
    void rejectsReversedVersionRange() throws Exception {
        String body = """
                {"name": "campaign", "artifactId": 1, "targetVersion": "1.0.1",
                 "target": {"model": "model-a", "hwVersions": ["hw-1"], "regions": ["KR"],
                            "currentVersionMin": "2.0", "currentVersionMax": "1.0"},
                 "startAt": "%s", "endAt": "%s"}""".formatted(START_AT, END_AT);

        perform(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 목표 버전이 점으로 나눈 숫자 형식이 아니면 400 INVALID_INPUT 이고 등록하지 않는다")
    void rejectsNonDottedTargetVersion() throws Exception {
        String body = """
                {"name": "campaign", "artifactId": 1, "targetVersion": "v1.0.1", "target": %s,
                 "startAt": "%s", "endAt": "%s"}""".formatted(TARGET, START_AT, END_AT);

        perform(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(campaignRegistrationService, never()).register(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 파일이 없으면 404 ARTIFACT_NOT_FOUND 로 응답한다")
    void respondsArtifactNotFound() throws Exception {
        given(campaignRegistrationService.register(any()))
                .willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));

        perform(body(START_AT, END_AT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ArtifactErrorCode.ARTIFACT_NOT_FOUND.getCode()));
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 중복 활성 캠페인이 있으면 409 ACTIVE_CAMPAIGN_EXISTS 로 응답한다")
    void respondsActiveCampaignExists() throws Exception {
        given(campaignRegistrationService.register(any()))
                .willThrow(new BusinessException(CampaignErrorCode.ACTIVE_CAMPAIGN_EXISTS));

        perform(body(START_AT, END_AT))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.ACTIVE_CAMPAIGN_EXISTS.getCode()));
    }

    @Test
    @DisplayName("#191: 카나리 승격: 승격한 캠페인 상세를 200 으로 응답한다")
    void promotesRollout() throws Exception {
        CampaignRolloutDetail rollout = new CampaignRolloutDetail(
                RolloutSelectionMethod.RATIO,
                List.of(),
                List.of(1, 10, 100),
                RolloutPromotionMode.MANUAL,
                null,
                null,
                2,
                Instant.parse(START_AT));
        given(rolloutPromotionService.promote(1L, 1))
                .willReturn(new CampaignDetail(
                        1L,
                        "campaign",
                        10L,
                        "1.1.0",
                        new CampaignTargetDetail("model-a", List.of(), List.of(), List.of(), null, null),
                        CampaignStatus.ACTIVE,
                        Instant.parse(START_AT),
                        Instant.parse(END_AT),
                        Instant.parse(CREATED_AT),
                        rollout));

        performPromote("""
                        {"fromStage": 1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.campaignId").value(1))
                .andExpect(jsonPath("$.data.rollout.currentStage").value(2));
    }

    @ParameterizedTest
    @EnumSource(
            value = CampaignErrorCode.class,
            names = {"ROLLOUT_NOT_CONFIGURED", "CAMPAIGN_NOT_PROMOTABLE", "ROLLOUT_STAGE_CHANGED", "ROLLOUT_LAST_STAGE"
            })
    @DisplayName("#191: 카나리 승격: 지금 캠페인 상태로 승격할 수 없으면 409 와 그 이유의 코드로 응답한다")
    void respondsNotPromotable(CampaignErrorCode errorCode) throws Exception {
        given(rolloutPromotionService.promote(1L, 1)).willThrow(new BusinessException(errorCode));

        performPromote("""
                        {"fromStage": 1}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(errorCode.getCode()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"fromStage\": null}", "{\"fromStage\": 0}"})
    @DisplayName("#191: 카나리 승격: 현재 단계가 없거나 1 보다 작으면 400 INVALID_INPUT 이고 승격하지 않는다")
    void rejectsMissingFromStage(String body) throws Exception {
        performPromote(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(rolloutPromotionService, never()).promote(any(), anyInt());
    }

    @Test
    @DisplayName("#191: 카나리 정책 변경: 바뀐 뒤 값을 커맨드로 넘기고 캠페인 상세를 200 으로 응답한다")
    void changesRolloutPolicy() throws Exception {
        given(rolloutPolicyChangeService.changePolicy(any(), any())).willReturn(detailWithoutRollout());

        performChangeRolloutPolicy("""
                        {"stages": [1, 50, 100], "promotion": "AUTO",
                         "autoPromotion": {"minSuccessRate": 95, "minReportCount": 10, "minWaitMinutes": 60},
                         "autoHalt": {"maxFailureRate": 5, "minReportCount": 20}}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data.campaignId").value(1));

        ArgumentCaptor<ChangeRolloutPolicyCommand> command = ArgumentCaptor.forClass(ChangeRolloutPolicyCommand.class);
        verify(rolloutPolicyChangeService).changePolicy(eq(1L), command.capture());
        assertThat(command.getValue().stages().getCumulativePercents()).containsExactly(1, 50, 100);
        assertThat(command.getValue().promotion().getAutoCondition()).contains(new AutoPromotionCondition(95, 10, 60));
        assertThat(command.getValue().autoHalt()).isEqualTo(new AutoHaltCondition(5, 20));
    }

    @Test
    @DisplayName("#191: 카나리 정책 변경: 자동 중단 기준을 생략하면 자동 중단을 끄는 커맨드를 넘긴다")
    void turnsOffAutoHaltWhenOmitted() throws Exception {
        given(rolloutPolicyChangeService.changePolicy(any(), any())).willReturn(detailWithoutRollout());

        performChangeRolloutPolicy("""
                        {"stages": [1, 10, 100], "promotion": "MANUAL"}""").andExpect(status().isOk());

        ArgumentCaptor<ChangeRolloutPolicyCommand> command = ArgumentCaptor.forClass(ChangeRolloutPolicyCommand.class);
        verify(rolloutPolicyChangeService).changePolicy(any(), command.capture());
        assertThat(command.getValue().autoHalt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"promotion\": \"MANUAL\"}",
                "{\"stages\": [1, 10, 100]}",
                "{\"stages\": [1, 10, 90], \"promotion\": \"MANUAL\"}",
                "{\"stages\": [1, 10, 100], \"promotion\": \"AUTO\"}",
                "{\"stages\": [1, 10, 100], \"promotion\": \"MANUAL\", \"autoHalt\": {\"maxFailureRate\": 5}}"
            })
    @DisplayName("#191: 카나리 정책 변경: 값이 없거나 정책 규칙을 어기면 400 INVALID_INPUT 이고 바꾸지 않는다")
    void rejectsInvalidRolloutPolicy(String body) throws Exception {
        performChangeRolloutPolicy(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(CommonErrorCode.INVALID_INPUT.getCode()));

        verify(rolloutPolicyChangeService, never()).changePolicy(any(), any());
    }

    @ParameterizedTest
    @EnumSource(
            value = CampaignErrorCode.class,
            names = {"ROLLOUT_NOT_CONFIGURED", "ROLLOUT_POLICY_NOT_CHANGEABLE"})
    @DisplayName("#191: 카나리 정책 변경: 지금 캠페인 상태로 바꿀 수 없으면 409 와 그 이유의 코드로 응답한다")
    void respondsRolloutPolicyNotChangeable(CampaignErrorCode errorCode) throws Exception {
        given(rolloutPolicyChangeService.changePolicy(any(), any())).willThrow(new BusinessException(errorCode));

        performChangeRolloutPolicy("""
                        {"stages": [1, 10, 100], "promotion": "MANUAL"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(errorCode.getCode()));
    }

    @Test
    @DisplayName("#239: 캠페인 삭제: 삭제하고 data 가 null 인 200 공통 응답으로 응답한다")
    void deletesCampaign() throws Exception {
        mockMvc.perform(delete(URL + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value(SuccessCode.OK.getCode()))
                .andExpect(jsonPath("$.data").isEmpty());

        verify(campaignDeletionService).delete(1L);
    }

    @Test
    @DisplayName("#239: 캠페인 삭제: 캠페인이 없으면 404 CAMPAIGN_NOT_FOUND 로 응답한다")
    void respondsCampaignNotFoundOnDelete() throws Exception {
        willThrow(new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND))
                .given(campaignDeletionService)
                .delete(1L);

        mockMvc.perform(delete(URL + "/1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.CAMPAIGN_NOT_FOUND.getCode()));
    }

    @Test
    @DisplayName("#274: 캠페인 삭제: 진행 중인 캠페인이면 409 CAMPAIGN_IN_PROGRESS 로 응답한다")
    void respondsCampaignInProgressOnDelete() throws Exception {
        willThrow(new BusinessException(CampaignErrorCode.CAMPAIGN_IN_PROGRESS))
                .given(campaignDeletionService)
                .delete(1L);

        mockMvc.perform(delete(URL + "/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(CampaignErrorCode.CAMPAIGN_IN_PROGRESS.getCode()));
    }

    private CampaignDetail detailWithoutRollout() {
        return new CampaignDetail(
                1L,
                "campaign",
                10L,
                "1.1.0",
                new CampaignTargetDetail("model-a", List.of(), List.of(), List.of(), null, null),
                CampaignStatus.ACTIVE,
                Instant.parse(START_AT),
                Instant.parse(END_AT),
                Instant.parse(CREATED_AT),
                null);
    }

    private ResultActions performChangeRolloutPolicy(String body) throws Exception {
        return mockMvc.perform(patch(URL + "/1/rollout")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions performPromote(String body) throws Exception {
        return mockMvc.perform(post(URL + "/1/rollout/promote")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions perform(String body) throws Exception {
        return mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions performChangeStatus(String body) throws Exception {
        return mockMvc.perform(
                patch(URL + "/1").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String body(String startAt, String endAt) {
        return """
                {"name": "campaign", "artifactId": 1, "targetVersion": "1.0.1", "target": %s,
                 "startAt": "%s", "endAt": "%s"}""".formatted(TARGET, startAt, endAt);
    }

    private static String bodyWithRollout(String rollout) {
        return """
                {"name": "campaign", "artifactId": 1, "targetVersion": "1.0.1", "target": %s,
                 "startAt": "%s", "endAt": "%s", "rollout": %s}""".formatted(TARGET, START_AT, END_AT, rollout);
    }
}
