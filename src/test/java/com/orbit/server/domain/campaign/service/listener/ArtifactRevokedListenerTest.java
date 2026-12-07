package com.orbit.server.domain.campaign.service.listener;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.artifact.service.ArtifactRevocationService;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeTrigger;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.jdbc.JdbcTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 파일 폐기가 커밋된 뒤에만 그 파일을 배포하던 캠페인을 끝내는지 실제 커밋으로 확인한다. (#220) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ArtifactRevokedListenerTest {

    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final CampaignPeriod PERIOD = new CampaignPeriod(START, START.plus(Duration.ofDays(365)));
    private static final String REASON = "부팅 후 CAN 통신 오류";

    @Autowired
    private ArtifactRevocationService artifactRevocationService;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    // 커밋 뒤 동작을 확인하느라 트랜잭션 롤백에 기대지 않으므로 지운다. 캠페인 하위 테이블은 FK 의 ON DELETE CASCADE 로 함께 지워진다.
    // 커넥션이 자동 커밋 꺼진 채로 나오므로 트랜잭션 안에서 지워야 커밋된다
    @AfterEach
    void tearDown() {
        transactionTemplate.executeWithoutResult(
                status -> JdbcTestUtils.deleteFromTables(jdbcTemplate, "campaign", "artifact"));
    }

    @Test
    @DisplayName("#220: 파일을 폐기하면 그 파일의 활성·일시 중지 캠페인을 수동 비활성화로 끝내고 다른 파일의 캠페인은 그대로 둔다")
    void deactivatesCampaignsOfRevokedArtifact() {
        Long revokedArtifactId = saveArtifact("1.0.1");
        Long active = saveCampaign(revokedArtifactId, CampaignStatus.ACTIVE);
        Long paused = saveCampaign(revokedArtifactId, CampaignStatus.PAUSED);
        Long other = saveCampaign(saveArtifact("1.0.2"), CampaignStatus.ACTIVE);

        artifactRevocationService.revoke(revokedArtifactId, REASON);

        assertThat(statusOf(active)).isEqualTo(CampaignStatus.INACTIVE);
        assertThat(statusOf(paused)).isEqualTo(CampaignStatus.INACTIVE);
        assertThat(statusOf(other)).isEqualTo(CampaignStatus.ACTIVE);
        assertThat(campaignRepository.findById(active).orElseThrow().getLastChange())
                .hasValueSatisfying(change -> {
                    assertThat(change.action()).isEqualTo(CampaignChangeAction.DEACTIVATED);
                    assertThat(change.trigger()).isEqualTo(CampaignChangeTrigger.MANUAL);
                });
    }

    @Test
    @DisplayName("#220: 폐기가 롤백되면 캠페인을 끝내지 않는다")
    void keepsCampaignsWhenRevocationRolledBack() {
        Long artifactId = saveArtifact("1.0.1");
        Long campaignId = saveCampaign(artifactId, CampaignStatus.ACTIVE);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            artifactRevocationService.revoke(artifactId, REASON);
            status.setRollbackOnly();
        });

        assertThat(statusOf(campaignId)).isEqualTo(CampaignStatus.ACTIVE);
    }

    private CampaignStatus statusOf(Long campaignId) {
        return campaignRepository.findById(campaignId).orElseThrow().getStatus();
    }

    private Long saveArtifact(String version) {
        ArtifactRelease release = new ArtifactRelease("model-a", version);
        return artifactRepository
                .save(new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE))
                .getId();
    }

    private Long saveCampaign(Long artifactId, CampaignStatus status) {
        CampaignTarget target = new CampaignTarget("model-a", Set.of("hw-1"), Set.of("KR"), Set.of("factory-1"));
        Campaign campaign = new Campaign(
                new CampaignName("campaign"),
                artifactId,
                new CampaignCondition(target, VersionRange.unbounded(), PERIOD));
        campaign.changeStatus(status, START);
        return campaignRepository.save(campaign).getId();
    }
}
