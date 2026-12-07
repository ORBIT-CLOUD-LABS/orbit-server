package com.orbit.server.domain.campaign.service;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignCondition;
import com.orbit.server.domain.campaign.domain.CampaignName;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignTarget;
import com.orbit.server.domain.campaign.domain.VersionRange;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
import com.orbit.server.domain.campaign.dto.command.ReportedVehicleCommand;
import com.orbit.server.domain.campaign.dto.result.RolloutJudgeOutcome;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.jdbc.JdbcTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 여러 Pod 의 판정이 겹치는 상황은 판정마다 별도 트랜잭션이 커밋돼야 재현되므로, 테스트를 트랜잭션으로 묶지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RolloutAutoJudgeConcurrencyTest {

    private static final int POD_COUNT = 4;
    // 비율 [1, 10, 100] 의 1단계는 버킷 10,000 미만
    private static final int STAGE_1_CUTOFF = 10_000;
    private static final int REPORT_COUNT = 10;

    @Autowired
    private RolloutAutoJudgeService service;

    @Autowired
    private ArtifactRepository artifactRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private Clock clock;

    // 트랜잭션 롤백에 기대지 않으므로 다른 DB 테스트에 데이터가 남지 않게 지운다. 정책·대상 조건 테이블은 FK 의 ON DELETE CASCADE 로 함께 지워진다.
    // 커넥션이 자동 커밋 꺼진 채로 나오므로 트랜잭션 안에서 지워야 커밋된다
    @AfterEach
    void tearDown() {
        transactionTemplate.executeWithoutResult(
                status -> JdbcTestUtils.deleteFromTables(jdbcTemplate, "campaign", "artifact"));
    }

    @Test
    @DisplayName("#193: 여러 Pod 가 같은 결과로 동시에 판정해도 한 번만 승격한다")
    void promotesOnlyOnce() throws Exception {
        Long campaignId = save(RolloutPolicyFixture.judgedBy(new AutoPromotionCondition(90, REPORT_COUNT, 0), null));
        List<ReportedVehicleCommand> reported = stage1Results(campaignId, true);

        List<RolloutJudgeOutcome> outcomes = judgeConcurrently(campaignId, reported);

        assertThat(outcomes).containsOnlyOnce(RolloutJudgeOutcome.PROMOTED).doesNotContain(RolloutJudgeOutcome.HALTED);
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT rollout_current_stage FROM campaign WHERE id = ?", Integer.class, campaignId))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("#193: 여러 Pod 가 같은 결과로 동시에 판정해도 한 번만 일시 중지한다")
    void haltsOnlyOnce() throws Exception {
        Long campaignId = save(RolloutPolicyFixture.judgedBy(null, new AutoHaltCondition(20, REPORT_COUNT)));
        List<ReportedVehicleCommand> reported = stage1Results(campaignId, false);

        List<RolloutJudgeOutcome> outcomes = judgeConcurrently(campaignId, reported);

        assertThat(outcomes).containsOnlyOnce(RolloutJudgeOutcome.HALTED);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM campaign WHERE id = ?", String.class, campaignId))
                .isEqualTo("PAUSED");
    }

    // 모든 판정이 출발선에서 기다리게 한 뒤 한꺼번에 풀어 잠금 구간이 겹치게 한다
    private List<RolloutJudgeOutcome> judgeConcurrently(Long campaignId, List<ReportedVehicleCommand> reported)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        Callable<RolloutJudgeOutcome> judgement = () -> {
            start.await();
            return service.judge(campaignId, reported);
        };
        try (ExecutorService executor = Executors.newFixedThreadPool(POD_COUNT)) {
            List<Future<RolloutJudgeOutcome>> futures = IntStream.range(0, POD_COUNT)
                    .mapToObj(i -> executor.submit(judgement))
                    .toList();
            start.countDown();
            List<RolloutJudgeOutcome> outcomes = new ArrayList<>();
            for (Future<RolloutJudgeOutcome> future : futures) {
                outcomes.add(future.get());
            }
            return outcomes;
        }
    }

    // 버킷은 캠페인 ID 와 차량 식별자의 해시라, 1단계에 드는 식별자를 찾아 쓴다
    private static List<ReportedVehicleCommand> stage1Results(Long campaignId, boolean succeeded) {
        return Stream.iterate(0, i -> i + 1)
                .map(i -> "vehicle-" + i)
                .filter(externalId -> RolloutBucket.of(campaignId, externalId).value() < STAGE_1_CUTOFF)
                .limit(REPORT_COUNT)
                .map(externalId -> new ReportedVehicleCommand(externalId, "KR", "factory-1", succeeded))
                .toList();
    }

    private Long save(RolloutPolicy policy) {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        Long artifactId = artifactRepository.save(artifact).getId();
        Instant now = clock.instant();
        CampaignPeriod period = new CampaignPeriod(now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(1)));
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of(), Set.of(), Set.of()), VersionRange.unbounded(), period);
        return campaignRepository
                .save(new Campaign(
                        new CampaignName("campaign"),
                        artifactId,
                        condition,
                        policy,
                        new StageAudience(0, 0),
                        period.startAt()))
                .getId();
    }
}
