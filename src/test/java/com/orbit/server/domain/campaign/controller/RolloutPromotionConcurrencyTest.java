package com.orbit.server.domain.campaign.controller;

import static com.orbit.server.domain.artifact.domain.ArtifactSignatureFixture.SIGNATURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.selection.StageAudience;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.jdbc.JdbcTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 동시 승격은 요청마다 별도 트랜잭션이 커밋돼야 재현되므로, 테스트를 트랜잭션으로 묶지 않고 실제 요청 흐름으로 검증한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RolloutPromotionConcurrencyTest {

    private static final int REQUEST_COUNT = 2;

    @Autowired
    private MockMvc mockMvc;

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

    @Value("${orbit.admin.token}")
    private String adminToken;

    private Long campaignId;

    @BeforeEach
    void setUp() {
        ArtifactRelease release = new ArtifactRelease("model-a", "1.0.1");
        Artifact artifact = new Artifact(release, new ArtifactFile("a".repeat(64), 1, release.originPath()), SIGNATURE);
        Long artifactId = artifactRepository.save(artifact).getId();
        Instant now = clock.instant();
        CampaignPeriod period = new CampaignPeriod(now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(1)));
        CampaignCondition condition = new CampaignCondition(
                new CampaignTarget("model-a", Set.of(), Set.of(), Set.of()), VersionRange.unbounded(), period);
        campaignId = campaignRepository
                .save(new Campaign(
                        new CampaignName("campaign"),
                        artifactId,
                        condition,
                        RolloutPolicyFixture.ratio(),
                        new StageAudience(0, 0),
                        period.startAt()))
                .getId();
    }

    // 트랜잭션 롤백에 기대지 않으므로 다른 DB 테스트에 데이터가 남지 않게 지운다. 정책·대상 조건 테이블은 FK 의 ON DELETE CASCADE 로 함께 지워진다.
    // 커넥션이 자동 커밋 꺼진 채로 나오므로 트랜잭션 안에서 지워야 커밋된다
    @AfterEach
    void tearDown() {
        transactionTemplate.executeWithoutResult(
                status -> JdbcTestUtils.deleteFromTables(jdbcTemplate, "campaign", "artifact"));
    }

    @Test
    @DisplayName("#191: 같은 단계에서 승격 요청이 동시에 오면 한 건만 200 으로 승격하고 나머지는 409 로 거절한다")
    void promotesOnlyOnceForConcurrentRequests() throws Exception {
        List<Integer> statuses = sendConcurrently(() -> promote(1));

        assertThat(statuses).containsExactlyInAnyOrder(HttpStatus.OK.value(), HttpStatus.CONFLICT.value());
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT rollout_current_stage FROM campaign WHERE id = ?", Integer.class, campaignId))
                .isEqualTo(2);
    }

    // 모든 요청이 출발선에서 기다리게 한 뒤 한꺼번에 풀어 단계 확인 구간이 겹치게 한다
    private static List<Integer> sendConcurrently(Callable<Integer> request) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> waitingRequest = () -> {
            start.await();
            return request.call();
        };
        try (ExecutorService executor = Executors.newFixedThreadPool(REQUEST_COUNT)) {
            List<Future<Integer>> futures = IntStream.range(0, REQUEST_COUNT)
                    .mapToObj(i -> executor.submit(waitingRequest))
                    .toList();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
            return statuses;
        }
    }

    private int promote(int fromStage) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/campaigns/" + campaignId + "/rollout/promote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromStage": %d}""".formatted(fromStage)))
                .andReturn()
                .getResponse()
                .getStatus();
    }
}
