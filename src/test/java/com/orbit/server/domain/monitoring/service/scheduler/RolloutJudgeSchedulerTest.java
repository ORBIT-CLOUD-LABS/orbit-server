package com.orbit.server.domain.monitoring.service.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.orbit.server.domain.monitoring.service.CampaignRolloutJudgeService;
import com.orbit.server.domain.monitoring.service.config.RolloutJudgeProperties;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RolloutJudgeSchedulerTest {

    private static final Duration INTERVAL = Duration.ofMillis(20);

    private final AtomicInteger started = new AtomicInteger();
    private final AtomicInteger judgements = new AtomicInteger();
    private final AtomicBoolean holdJudgement = new AtomicBoolean();
    private final AtomicBoolean stopRequestedAtEnd = new AtomicBoolean();
    private final Set<String> threadNames = ConcurrentHashMap.newKeySet();
    private final RolloutJudgeScheduler scheduler = schedulerCountingJudgements();

    @AfterEach
    void stopScheduler() {
        holdJudgement.set(false);
        scheduler.stop();
    }

    @Test
    @DisplayName("#193: 시작하면 설정한 주기로 카나리 캠페인을 반복해서 판정한다")
    void judgesRepeatedlyAfterStart() {
        scheduler.start();

        await().atMost(Duration.ofSeconds(2)).until(() -> judgements.get() >= 3);
        assertThat(scheduler.isRunning()).isTrue();
    }

    // 기본 스케줄러를 쓰면 결과 보고를 읽는 동안 대시보드 SSE 조회·keep-alive 가 함께 멈춘다
    @Test
    @DisplayName("#193: Spring 기본 스케줄러가 아닌 판정 전용 스레드에서 판정한다")
    void judgesOnDedicatedThread() {
        scheduler.start();

        await().atMost(Duration.ofSeconds(2)).until(() -> judgements.get() >= 1);
        assertThat(threadNames).allMatch(name -> name.startsWith(RolloutJudgeScheduler.THREAD_NAME_PREFIX));
    }

    // 멈출 때 진행 중인 판정은 기다리지 않으므로 그 1회는 멈춘 뒤에 끝날 수 있다. 멈추는 순간 판정이 돌고 있게 만들어
    // 그 1회만 끝나고 다음 주기는 돌지 않는지 본다
    @Test
    @DisplayName("#193: 멈추면 진행 중이던 판정만 끝나고 더 이상 판정하지 않는다")
    void stopsJudging() throws InterruptedException {
        scheduler.start();
        await().atMost(Duration.ofSeconds(2)).until(() -> judgements.get() >= 1);
        holdJudgement.set(true);
        int startedBeforeHold = started.get();
        await().atMost(Duration.ofSeconds(2)).until(() -> started.get() > startedBeforeHold);

        scheduler.stop();
        int judgementsAtStop = judgements.get();
        holdJudgement.set(false);
        Thread.sleep(INTERVAL.multipliedBy(5));

        assertThat(scheduler.isRunning()).isFalse();
        assertThat(judgements.get()).isEqualTo(judgementsAtStop + 1);
        // 끊긴 판정을 장애로 세지 않도록, 진행 중이던 판정에 종료 중임을 알린다
        assertThat(stopRequestedAtEnd).isTrue();
    }

    private RolloutJudgeScheduler schedulerCountingJudgements() {
        CampaignRolloutJudgeService judgeService = mock(CampaignRolloutJudgeService.class);
        // 멈출 때 스케줄러가 스레드를 인터럽트하므로, 잡아 둔 판정이 인터럽트로 먼저 끝나지 않도록 대기 대신 돌며 기다린다
        doAnswer(invocation -> {
                    threadNames.add(Thread.currentThread().getName());
                    started.incrementAndGet();
                    while (holdJudgement.get()) {
                        Thread.onSpinWait();
                    }
                    BooleanSupplier stopRequested = invocation.getArgument(0);
                    stopRequestedAtEnd.set(stopRequested.getAsBoolean());
                    judgements.incrementAndGet();
                    return null;
                })
                .when(judgeService)
                .judgeAll(any());
        return new RolloutJudgeScheduler(judgeService, new RolloutJudgeProperties(INTERVAL));
    }
}
