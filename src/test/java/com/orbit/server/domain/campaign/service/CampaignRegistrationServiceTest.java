package com.orbit.server.domain.campaign.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.orbit.server.domain.artifact.domain.ArtifactStatus;
import com.orbit.server.domain.artifact.dto.projection.ArtifactSummary;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.service.ArtifactQueryService;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.TargetRelease;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.selection.RatioSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutSelector;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.RegisterCampaignCommand;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class CampaignRegistrationServiceTest {

    private static final Long ARTIFACT_ID = 1L;
    private static final Long MISSING_ARTIFACT_ID = 2L;
    private static final Long REVOKED_ARTIFACT_ID = 3L;
    private static final ArtifactSummary ARTIFACT = new ArtifactSummary(
            ARTIFACT_ID,
            "model-a",
            "1.0.1",
            1,
            "a".repeat(64),
            "/firmware/model-a/1.0.1/firmware.bin",
            "signature",
            "v1",
            Instant.EPOCH,
            ArtifactStatus.AVAILABLE,
            null,
            null);
    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(1)));
    // 적용 기간 중의 등록이라 카나리 첫 단계가 이 시각에 시작한다
    private static final Instant REGISTERED_AT = START.plus(Duration.ofHours(1));

    // 카나리 정책 없는 요청으로 캠페인을 만들 때 쓴다. 정책이 없으면 대상 수를 세지 않아야 한다
    private static final BiFunction<CampaignTarget, RolloutSelector, StageAudience> NOT_COUNTED =
            (target, selector) -> {
                throw new AssertionError("카나리 정책 없는 캠페인은 대상 수를 세지 않는다.");
            };

    private CampaignRepository campaignRepository;
    private RolloutAudienceCounter rolloutAudienceCounter;
    private CampaignRegistrationService service;

    @BeforeEach
    void setUp() {
        ArtifactQueryService artifactQueryService = mock(ArtifactQueryService.class);
        given(artifactQueryService.lockAndGetAvailableById(ARTIFACT_ID)).willReturn(ARTIFACT);
        given(artifactQueryService.lockAndGetAvailableById(MISSING_ARTIFACT_ID))
                .willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_NOT_FOUND));
        given(artifactQueryService.lockAndGetAvailableById(REVOKED_ARTIFACT_ID))
                .willThrow(new BusinessException(ArtifactErrorCode.ARTIFACT_REVOKED));
        campaignRepository = mock(CampaignRepository.class);
        // ID 는 DB 가 채우므로 저장할 때 흉내 낸다
        given(campaignRepository.save(any())).willAnswer(invocation -> {
            Campaign campaign = invocation.getArgument(0);
            ReflectionTestUtils.setField(campaign, "id", 1L);
            return campaign;
        });
        rolloutAudienceCounter = mock(RolloutAudienceCounter.class);
        given(rolloutAudienceCounter.count(any(), any())).willReturn(new StageAudience(1000, 0));
        service = new CampaignRegistrationService(
                artifactQueryService,
                campaignRepository,
                rolloutAudienceCounter,
                Clock.fixed(REGISTERED_AT, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책과 함께 등록하면 1단계에서 시작하는 캠페인으로 저장한다")
    void registersCampaignWithRollout() {
        RegisterCampaignCommand command = commandOf(
                ARTIFACT_ID,
                new TargetRelease("model-a", "1.0.1"),
                VersionRange.unbounded(),
                RolloutPolicyFixture.ratio());

        service.register(command);

        ArgumentCaptor<Campaign> captor = ArgumentCaptor.forClass(Campaign.class);
        verify(campaignRepository).save(captor.capture());
        CampaignRollout rollout = captor.getValue().getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(1);
        assertThat(rollout.getStageStartedAt()).isEqualTo(REGISTERED_AT);
    }

    @Test
    @DisplayName("#190: 카나리 정책과 함께 등록하면 대상 수를 세어 첫 단계(1%)의 경계를 기록한다")
    void recordsFirstStageCutoffsOnRegistration() {
        RegisterCampaignCommand command = commandOf(
                ARTIFACT_ID,
                new TargetRelease("model-a", "1.0.1"),
                VersionRange.unbounded(),
                RolloutPolicyFixture.ratio());

        service.register(command);

        ArgumentCaptor<Campaign> captor = ArgumentCaptor.forClass(Campaign.class);
        verify(campaignRepository).save(captor.capture());
        verify(rolloutAudienceCounter)
                .count(new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of()), new RatioSelector());
        CampaignRollout rollout = captor.getValue().getRollout().orElseThrow();
        // 1% = 버킷 10,000 개
        assertThat(rollout.includes(new RolloutBucket(9_999), "KR", "factory-1"))
                .isTrue();
        assertThat(rollout.includes(new RolloutBucket(10_000), "KR", "factory-1"))
                .isFalse();
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001(#189): 카나리 정책 없이 등록하면 정책 없는 캠페인으로 저장한다")
    void registersCampaignWithoutRollout() {
        service.register(commandOf(ARTIFACT_ID, new TargetRelease("model-a", "1.0.1")));

        ArgumentCaptor<Campaign> captor = ArgumentCaptor.forClass(Campaign.class);
        verify(campaignRepository).save(captor.capture());
        assertThat(captor.getValue().getRollout()).isEmpty();
        verify(rolloutAudienceCounter, never()).count(any(), any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 파일과 차종·목표 버전이 맞으면 활성 캠페인으로 등록한다")
    void registersCampaign() {
        Long campaignId = service.register(commandOf(ARTIFACT_ID, new TargetRelease("model-a", "1.0.1")));

        assertThat(campaignId).isEqualTo(1L);
        verify(campaignRepository).save(any());
    }

    @Test
    @DisplayName("VEHICLE-POL-001: 목표 버전 표기가 파일 버전과 달라도 비교 규칙상 같으면 등록한다")
    void registersCampaignWithEquivalentTargetVersion() {
        Long campaignId = service.register(commandOf(ARTIFACT_ID, new TargetRelease("model-a", "1.0.1.0")));

        assertThat(campaignId).isEqualTo(1L);
        verify(campaignRepository).save(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 파일이 없으면 404 ARTIFACT_NOT_FOUND 이고 저장하지 않는다")
    void rejectsMissingArtifact() {
        RegisterCampaignCommand command = commandOf(MISSING_ARTIFACT_ID, new TargetRelease("model-a", "1.0.1"));

        assertThatThrownBy(() -> service.register(command))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ArtifactErrorCode.ARTIFACT_NOT_FOUND);
        verify(campaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("#220: 폐기한 파일이면 409 ARTIFACT_REVOKED 이고 저장하지 않는다")
    void rejectsRevokedArtifact() {
        RegisterCampaignCommand command = commandOf(REVOKED_ARTIFACT_ID, new TargetRelease("model-a", "1.0.1"));

        assertThatThrownBy(() -> service.register(command))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ArtifactErrorCode.ARTIFACT_REVOKED);
        verify(campaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 목표 버전이 파일 버전과 다르면 400 이고 저장하지 않는다")
    void rejectsDifferentTargetVersion() {
        RegisterCampaignCommand command = commandOf(ARTIFACT_ID, new TargetRelease("model-a", "1.0.0"));

        assertThatThrownBy(() -> service.register(command)).isInstanceOf(InvalidValueException.class);
        verify(campaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("CAMPAIGN-REQ-001: 대상 차종이 파일 차종과 다르면 400 이고 저장하지 않는다")
    void rejectsDifferentModel() {
        RegisterCampaignCommand command = commandOf(ARTIFACT_ID, new TargetRelease("model-b", "1.0.1"));

        assertThatThrownBy(() -> service.register(command)).isInstanceOf(InvalidValueException.class);
        verify(campaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 같은 대상 조건과 목표 버전의 활성 캠페인이 있으면 409 ACTIVE_CAMPAIGN_EXISTS 이고 저장하지 않는다")
    void rejectsDuplicateActiveCampaign() {
        RegisterCampaignCommand command = commandOf(ARTIFACT_ID, new TargetRelease("model-a", "1.0.1"));
        // 상태·대상 차종 필터는 CampaignRepositoryTest 에서 검증하므로 같은 조건의 진행 중 캠페인이 있다고 둔다
        given(campaignRepository.findAllInProgressByModel("model-a"))
                .willReturn(List.of(command.toCampaign(NOT_COUNTED, REGISTERED_AT)));

        assertThatThrownBy(() -> service.register(command))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.ACTIVE_CAMPAIGN_EXISTS);
        verify(campaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("CAMPAIGN-POL-001: 현재 버전 범위의 표기만 다른 활성 캠페인이 있으면 409 ACTIVE_CAMPAIGN_EXISTS 이고 저장하지 않는다")
    void rejectsDuplicateActiveCampaignWithEquivalentVersionRange() {
        TargetRelease release = new TargetRelease("model-a", "1.0.1");
        Campaign active =
                commandOf(ARTIFACT_ID, release, new VersionRange("1.0", null)).toCampaign(NOT_COUNTED, REGISTERED_AT);
        given(campaignRepository.findAllInProgressByModel("model-a")).willReturn(List.of(active));
        RegisterCampaignCommand command = commandOf(ARTIFACT_ID, release, new VersionRange("1.0.0", null));

        assertThatThrownBy(() -> service.register(command))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.ACTIVE_CAMPAIGN_EXISTS);
        verify(campaignRepository, never()).save(any());
    }

    private static RegisterCampaignCommand commandOf(Long artifactId, TargetRelease release) {
        return commandOf(artifactId, release, VersionRange.unbounded());
    }

    private static RegisterCampaignCommand commandOf(Long artifactId, TargetRelease release, VersionRange range) {
        return commandOf(artifactId, release, range, null);
    }

    private static RegisterCampaignCommand commandOf(
            Long artifactId, TargetRelease release, VersionRange range, RolloutPolicy rollout) {
        return new RegisterCampaignCommand(
                new CampaignName("campaign"),
                artifactId,
                release,
                Set.of("hw-1"),
                Set.of("KR"),
                Set.of(),
                range,
                PERIOD,
                rollout);
    }
}
