package com.orbit.server.domain.monitoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFixture;
import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.domain.CampaignFixture;
import com.orbit.server.domain.campaign.domain.CampaignPeriod;
import com.orbit.server.domain.campaign.domain.CampaignStatus;
import com.orbit.server.domain.campaign.domain.change.CampaignChange;
import com.orbit.server.domain.campaign.domain.change.CampaignChangeAction;
import com.orbit.server.domain.campaign.domain.change.RolloutVerdict;
import com.orbit.server.domain.campaign.domain.rollout.AutoHaltCondition;
import com.orbit.server.domain.campaign.domain.rollout.AutoPromotionCondition;
import com.orbit.server.domain.campaign.domain.rollout.CampaignRollout;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicy;
import com.orbit.server.domain.campaign.domain.rollout.RolloutPolicyFixture;
import com.orbit.server.domain.campaign.domain.rollout.selection.RolloutBucket;
import com.orbit.server.domain.campaign.dto.result.RolloutJudgeOutcome;
import com.orbit.server.domain.campaign.repository.CampaignRepository;
import com.orbit.server.domain.campaign.service.RolloutAutoJudgeService;
import com.orbit.server.domain.monitoring.repository.CampaignProgressRepository;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CampaignRolloutJudgeServiceTest {

    // 비율 [1, 10, 100] 의 1단계는 버킷 10,000 미만
    private static final int STAGE_1_CUTOFF = 10_000;
    private static final int REPORT_COUNT = 10;
    private static final BooleanSupplier NOT_STOPPING = () -> false;
    private static final String SUMMARY_LOG = "카나리 자동 판정 주기를 마쳤습니다";

    @Autowired
    private CampaignRolloutJudgeService service;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EntityManager em;

    @Autowired
    private Clock clock;

    private int savedArtifacts;

    @Test
    @DisplayName("#193: 저장된 결과 보고로 판정해 자동 승격 조건을 충족한 캠페인을 다음 단계로 올린다")
    void promotesWithReportedResults() {
        Long campaignId =
                saveCampaign(RolloutPolicyFixture.judgedBy(new AutoPromotionCondition(90, REPORT_COUNT, 0), null));
        insertStage1Results(campaignId, "SUCCEEDED");

        service.judgeAll(NOT_STOPPING);

        Campaign found = reload(campaignId);
        CampaignRollout rollout = found.getRollout().orElseThrow();
        assertThat(rollout.getCurrentStage()).isEqualTo(2);
        assertThat(found.getLastChange())
                .contains(CampaignChange.auto(
                        CampaignChangeAction.PROMOTED,
                        rollout.getStageStartedAt(),
                        new RolloutVerdict(REPORT_COUNT, 0)));
    }

    @Test
    @DisplayName("#193: 저장된 결과 보고의 실패율이 기준을 넘은 캠페인을 일시 중지한다")
    void haltsWithReportedFailures() {
        Long campaignId = saveCampaign(RolloutPolicyFixture.judgedBy(null, new AutoHaltCondition(20, REPORT_COUNT)));
        insertStage1Results(campaignId, "FAILED");

        service.judgeAll(NOT_STOPPING);

        Campaign found = reload(campaignId);
        assertThat(found.getStatus()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(found.getLastChange()).map(CampaignChange::verdict).contains(new RolloutVerdict(0, REPORT_COUNT));
    }

    @Test
    @DisplayName("#193: 결과 보고가 모자라면 바꾸지 않는다")
    void staysWithoutEnoughReports() {
        Long campaignId = saveCampaign(RolloutPolicyFixture.judgedBy(
                new AutoPromotionCondition(90, REPORT_COUNT + 1, 0), new AutoHaltCondition(20, REPORT_COUNT + 1)));
        insertStage1Results(campaignId, "FAILED");

        service.judgeAll(NOT_STOPPING);

        Campaign found = reload(campaignId);
        assertThat(found.getStatus()).isEqualTo(CampaignStatus.ACTIVE);
        assertThat(found.getRollout().orElseThrow().getCurrentStage()).isEqualTo(1);
    }

    @Test
    @DisplayName("#193: 한 캠페인의 판정이 실패해도 나머지 캠페인은 판정하고, 결과별 수와 주기 소요 시간을 지표로 남긴다")
    void keepsJudgingAfterFailure() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        CampaignProgressRepository progressRepository = mock(CampaignProgressRepository.class);
        when(autoJudgeService.findCandidateIds()).thenReturn(List.of(1L, 2L));
        when(progressRepository.findReportedVehicles(1L)).thenThrow(new IllegalStateException("조회 실패"));
        when(progressRepository.findReportedVehicles(2L)).thenReturn(List.of());
        when(autoJudgeService.judge(2L, List.of())).thenReturn(RolloutJudgeOutcome.STAYED);

        new CampaignRolloutJudgeService(autoJudgeService, progressRepository, new RolloutJudgeMetrics(registry))
                .judgeAll(NOT_STOPPING);

        verify(autoJudgeService).judge(2L, List.of());
        verify(autoJudgeService, never()).judge(eq(1L), anyList());
        assertThat(judgements(registry, RolloutJudgeMetrics.FAILED)).isEqualTo(1);
        assertThat(judgements(registry, "stayed")).isEqualTo(1);
        assertThat(judgements(registry, "promoted")).isZero();
        assertThat(judgements(registry, "halted")).isZero();
        assertThat(registry.get(RolloutJudgeMetrics.JUDGE_TIMER).timer().count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("#193: 판정할 캠페인을 읽지 못한 주기는 던지지 않고 실패로 센다")
    void countsFailureWhenCandidatesCannotBeRead() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        when(autoJudgeService.findCandidateIds()).thenThrow(new IllegalStateException("조회 실패"));

        new CampaignRolloutJudgeService(
                        autoJudgeService, mock(CampaignProgressRepository.class), new RolloutJudgeMetrics(registry))
                .judgeAll(NOT_STOPPING);

        assertThat(judgements(registry, RolloutJudgeMetrics.FAILED)).isEqualTo(1);
        assertThat(registry.get(RolloutJudgeMetrics.JUDGE_TIMER).timer().count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("#193: 종료 중에 판정이 끊기면 실패로 세지 않고 남은 캠페인은 판정하지 않는다")
    void stopsWithoutCountingFailureWhenStopRequested() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        CampaignProgressRepository progressRepository = mock(CampaignProgressRepository.class);
        AtomicBoolean stopping = new AtomicBoolean();
        when(autoJudgeService.findCandidateIds()).thenReturn(List.of(1L, 2L));
        // 스케줄러가 멈추면서 판정 중이던 조회가 끊긴다
        when(progressRepository.findReportedVehicles(1L)).thenAnswer(invocation -> {
            stopping.set(true);
            throw new IllegalStateException("종료로 끊긴 조회");
        });

        new CampaignRolloutJudgeService(autoJudgeService, progressRepository, new RolloutJudgeMetrics(registry))
                .judgeAll(stopping::get);

        verify(progressRepository, never()).findReportedVehicles(2L);
        assertThat(judgements(registry, RolloutJudgeMetrics.FAILED)).isZero();
    }

    @Test
    @DisplayName("#193: 종료 중에 후보 조회가 끊겨도 실패로 세지 않는다")
    void doesNotCountInterruptedCandidateLookupWhenStopRequested() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        when(autoJudgeService.findCandidateIds()).thenThrow(new IllegalStateException("종료로 끊긴 조회"));

        new CampaignRolloutJudgeService(
                        autoJudgeService, mock(CampaignProgressRepository.class), new RolloutJudgeMetrics(registry))
                .judgeAll(() -> true);

        assertThat(judgements(registry, RolloutJudgeMetrics.FAILED)).isZero();
    }

    @Test
    @DisplayName("#255: 판정 후보가 있던 주기는 후보 수와 결과별·실패 건수를 INFO 로 요약한다")
    void logsSummaryAtInfoWhenCandidatesExist() {
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        CampaignProgressRepository progressRepository = mock(CampaignProgressRepository.class);
        when(autoJudgeService.findCandidateIds()).thenReturn(List.of(1L, 2L, 3L));
        when(progressRepository.findReportedVehicles(1L)).thenThrow(new IllegalStateException("조회 실패"));
        when(progressRepository.findReportedVehicles(2L)).thenReturn(List.of());
        when(progressRepository.findReportedVehicles(3L)).thenReturn(List.of());
        when(autoJudgeService.judge(2L, List.of())).thenReturn(RolloutJudgeOutcome.PROMOTED);
        when(autoJudgeService.judge(3L, List.of())).thenReturn(RolloutJudgeOutcome.STAYED);

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CampaignRolloutJudgeService.class)) {
            serviceWith(autoJudgeService, progressRepository).judgeAll(NOT_STOPPING);

            assertThat(logs.levelOf(SUMMARY_LOG)).isEqualTo(Level.INFO);
            assertThat(logs.formattedMessageOf(SUMMARY_LOG))
                    .endsWith("후보=3건, 결과={PROMOTED=1, HALTED=0, STAYED=1}, 실패=1건");
        }
    }

    @Test
    @DisplayName("#255: 판정 후보가 없던 주기는 요약을 DEBUG 로 남긴다")
    void logsSummaryAtDebugWithoutCandidates() {
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        when(autoJudgeService.findCandidateIds()).thenReturn(List.of());

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CampaignRolloutJudgeService.class)) {
            serviceWith(autoJudgeService, mock(CampaignProgressRepository.class))
                    .judgeAll(NOT_STOPPING);

            assertThat(logs.levelOf(SUMMARY_LOG)).isEqualTo(Level.DEBUG);
            assertThat(logs.formattedMessageOf(SUMMARY_LOG)).contains("후보=0건");
        }
    }

    @Test
    @DisplayName("#255: 후보를 읽지 못한 주기는 후보가 없던 것처럼 보이지 않도록 요약을 남기지 않는다")
    void skipsSummaryWhenCandidatesCannotBeRead() {
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        when(autoJudgeService.findCandidateIds()).thenThrow(new IllegalStateException("조회 실패"));

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CampaignRolloutJudgeService.class)) {
            serviceWith(autoJudgeService, mock(CampaignProgressRepository.class))
                    .judgeAll(NOT_STOPPING);

            assertThat(logs.countOf(SUMMARY_LOG)).isZero();
        }
    }

    @Test
    @DisplayName("#255: 종료로 끊긴 판정이 실패 수에 섞이지 않도록 종료 중인 주기는 요약을 남기지 않는다")
    void skipsSummaryWhenStopRequested() {
        RolloutAutoJudgeService autoJudgeService = mock(RolloutAutoJudgeService.class);
        CampaignProgressRepository progressRepository = mock(CampaignProgressRepository.class);
        AtomicBoolean stopping = new AtomicBoolean();
        when(autoJudgeService.findCandidateIds()).thenReturn(List.of(1L));
        when(progressRepository.findReportedVehicles(1L)).thenAnswer(invocation -> {
            stopping.set(true);
            throw new IllegalStateException("종료로 끊긴 조회");
        });

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(CampaignRolloutJudgeService.class)) {
            serviceWith(autoJudgeService, progressRepository).judgeAll(stopping::get);

            assertThat(logs.countOf(SUMMARY_LOG)).isZero();
        }
    }

    private static CampaignRolloutJudgeService serviceWith(
            RolloutAutoJudgeService autoJudgeService, CampaignProgressRepository progressRepository) {
        return new CampaignRolloutJudgeService(
                autoJudgeService, progressRepository, new RolloutJudgeMetrics(new SimpleMeterRegistry()));
    }

    private static double judgements(SimpleMeterRegistry registry, String outcome) {
        return registry.get(RolloutJudgeMetrics.JUDGEMENTS)
                .tag(RolloutJudgeMetrics.OUTCOME_TAG, outcome)
                .counter()
                .count();
    }

    // 1단계에 드는 차량을 등록하고 그 차량이 보고한 결과를 넣는다. monitoring 은 테이블만 읽으므로 행을 바로 넣는다
    private void insertStage1Results(Long campaignId, String result) {
        Stream.iterate(0, i -> i + 1)
                .map(i -> "vehicle-" + i)
                .filter(externalId -> RolloutBucket.of(campaignId, externalId).value() < STAGE_1_CUTOFF)
                .limit(REPORT_COUNT)
                .forEach(externalId -> insertResult(campaignId, insertVehicle(externalId), result));
    }

    private Long insertVehicle(String externalId) {
        em.createNativeQuery("INSERT INTO vehicle (external_id, model, hw_version, region, factory)"
                        + " VALUES (:externalId, 'model-a', 'hw-1', 'KR', 'factory-1')")
                .setParameter("externalId", externalId)
                .executeUpdate();
        return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
    }

    private void insertResult(Long campaignId, Long vehicleId, String result) {
        em.createNativeQuery("INSERT INTO update_result"
                        + " (vehicle_id, campaign_id, result, failure_reason, finished_at)"
                        + " VALUES (:vehicleId, :campaignId, :result, :failureReason, :finishedAt)")
                .setParameter("vehicleId", vehicleId)
                .setParameter("campaignId", campaignId)
                .setParameter("result", result)
                .setParameter("failureReason", "FAILED".equals(result) ? "INSTALL_FAILED" : null)
                .setParameter("finishedAt", clock.instant())
                .executeUpdate();
    }

    // 판정은 지금 배포 중인 캠페인만 보므로 적용 기간을 지금 시각에 걸친다
    private Long saveCampaign(RolloutPolicy policy) {
        // 한 테스트 컨텍스트에서 차종·버전이 겹치지 않게 버전을 하나씩 올린다
        Artifact artifact = ArtifactFixture.of("model-a", "1.2." + savedArtifacts++);
        em.persist(artifact);
        Instant now = clock.instant();
        CampaignPeriod period = new CampaignPeriod(now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(1)));
        Campaign campaign = campaignRepository.save(CampaignFixture.campaign(artifact.getId(), period, policy));
        em.flush();
        em.clear();
        return campaign.getId();
    }

    // 변경 감지로 UPDATE 가 나갔는지 보도록 영속성 컨텍스트를 비우고 DB 에서 다시 읽는다
    private Campaign reload(Long campaignId) {
        em.flush();
        em.clear();
        return campaignRepository.findById(campaignId).orElseThrow();
    }
}
