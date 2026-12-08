package com.orbit.server.domain.campaign.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeTrigger;
import com.orbit.server.domain.campaign.dto.result.CampaignDetail;
import com.orbit.server.domain.campaign.exception.CampaignErrorCode;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import com.orbit.server.global.logging.LogKeys;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CampaignStatusChangeServiceTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant END = START.plus(Duration.ofDays(1));

    @Autowired
    private CampaignStatusChangeService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    // 보조 API(제안)라 요구사항 ID 가 없다
    @Test
    @DisplayName("캠페인 상태 변경: 활성 캠페인을 비활성으로 저장하고 상세를 돌려준다")
    void deactivatesCampaign() {
        Long campaignId = saveAndClear(saveArtifact());

        CampaignDetail detail = service.changeStatus(campaignId, CampaignStatus.INACTIVE);

        assertThat(detail.campaignId()).isEqualTo(campaignId);
        assertThat(detail.status()).isEqualTo(CampaignStatus.INACTIVE);
        assertThat(detail.targetVersion()).isEqualTo("1.1.0");
        assertThat(reloadStatus(campaignId)).isEqualTo(CampaignStatus.INACTIVE);
    }

    @Test
    @DisplayName("캠페인 상태 변경: 일시 중지한 캠페인을 저장하고, 재개하면 다시 활성으로 저장한다")
    void pausesAndResumesCampaign() {
        Long campaignId = saveAndClear(saveArtifact());

        CampaignDetail paused = service.changeStatus(campaignId, CampaignStatus.PAUSED);

        assertThat(paused.status()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(reloadStatus(campaignId)).isEqualTo(CampaignStatus.PAUSED);

        CampaignDetail resumed = service.changeStatus(campaignId, CampaignStatus.ACTIVE);

        assertThat(resumed.status()).isEqualTo(CampaignStatus.ACTIVE);
        assertThat(reloadStatus(campaignId)).isEqualTo(CampaignStatus.ACTIVE);
    }

    @Test
    @DisplayName("상태 변경 로그에 캠페인 ID 를 key-value 로 남겨 필드로 검색되게 한다")
    void logsCampaignIdAsKeyValue() {
        Long campaignId = saveAndClear(saveArtifact());

        try (LogKeyValueCaptor captor = LogKeyValueCaptor.of(CampaignStatusChangeService.class)) {
            service.changeStatus(campaignId, CampaignStatus.PAUSED);

            assertThat(captor.keyValuesOf("캠페인 상태를 바꿨습니다")).containsExactly(entry(LogKeys.CAMPAIGN_ID, campaignId));
        }
    }

    @Test
    @DisplayName("#191: 상태를 바꾸면 마지막 변경 사유를 수동 변경으로 저장한다")
    void savesManualLastChange() {
        Long campaignId = saveAndClear(saveArtifact());

        service.changeStatus(campaignId, CampaignStatus.PAUSED);

        em.flush();
        em.clear();
        CampaignChange lastChange = campaignRepository
                .findById(campaignId)
                .orElseThrow()
                .getLastChange()
                .orElseThrow();
        assertThat(lastChange.action()).isEqualTo(CampaignChangeAction.PAUSED);
        assertThat(lastChange.trigger()).isEqualTo(CampaignChangeTrigger.MANUAL);
    }

    @Test
    @DisplayName("캠페인 상태 변경: 일시 중지한 캠페인도 비활성으로 끝낼 수 있다")
    void deactivatesPausedCampaign() {
        Long campaignId = saveAndClear(saveArtifact());
        service.changeStatus(campaignId, CampaignStatus.PAUSED);

        service.changeStatus(campaignId, CampaignStatus.INACTIVE);

        assertThat(reloadStatus(campaignId)).isEqualTo(CampaignStatus.INACTIVE);
    }

    @ParameterizedTest
    @EnumSource(CampaignStatus.class)
    @DisplayName("캠페인 상태 변경: 지금과 같은 상태로 바꾸면 그대로 두고 상세를 돌려준다")
    void keepsStatusWhenSame(CampaignStatus status) {
        Long campaignId = saveAndClear(saveArtifact());
        service.changeStatus(campaignId, status);

        CampaignDetail detail = service.changeStatus(campaignId, status);

        assertThat(detail.status()).isEqualTo(status);
        assertThat(reloadStatus(campaignId)).isEqualTo(status);
    }

    @ParameterizedTest
    @EnumSource(value = CampaignStatus.class, names = "INACTIVE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("캠페인 상태 변경: 비활성 캠페인을 활성·일시 중지로 바꾸려 하면 CAMPAIGN_STATUS_NOT_CHANGEABLE 이고 바꾸지 않는다")
    void rejectsChangeFromInactive(CampaignStatus target) {
        Long campaignId = saveAndClear(saveArtifact());
        service.changeStatus(campaignId, CampaignStatus.INACTIVE);

        assertThatThrownBy(() -> service.changeStatus(campaignId, target))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.CAMPAIGN_STATUS_NOT_CHANGEABLE);
        assertThat(reloadStatus(campaignId)).isEqualTo(CampaignStatus.INACTIVE);
    }

    @Test
    @DisplayName("캠페인 상태 변경: 캠페인이 없으면 CAMPAIGN_NOT_FOUND")
    void rejectsNotFound() {
        assertThatThrownBy(() -> service.changeStatus(Long.MAX_VALUE, CampaignStatus.PAUSED))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", CampaignErrorCode.CAMPAIGN_NOT_FOUND);
    }

    private Long saveArtifact() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.1.0");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        em.persist(artifact);
        return artifact.getId();
    }

    private Long saveAndClear(Long artifactId) {
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of(), Set.of(), Set.of()),
                VersionRange.unbounded(),
                new CampaignPeriod(START, END));
        Campaign campaign = campaignRepository.save(new Campaign(new CampaignName("campaign"), artifactId, condition));
        em.flush();
        em.clear();
        return campaign.getId();
    }

    // 변경 감지로 UPDATE 가 나갔는지 보도록 영속성 컨텍스트를 비우고 DB 에서 다시 읽는다
    private CampaignStatus reloadStatus(Long campaignId) {
        em.flush();
        em.clear();
        return campaignRepository.findById(campaignId).orElseThrow().getStatus();
    }
}
