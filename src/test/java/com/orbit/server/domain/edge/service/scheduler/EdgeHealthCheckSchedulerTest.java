package com.orbit.server.domain.edge.service.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.orbit.server.domain.edge.domain.Coordinates;
import com.orbit.server.domain.edge.domain.Edge;
import com.orbit.server.domain.edge.domain.Edges;
import com.orbit.server.domain.edge.service.EdgeCatalog;
import com.orbit.server.domain.edge.service.EdgeHealthBoard;
import com.orbit.server.domain.edge.service.EdgeHealthCheckService;
import com.orbit.server.domain.edge.service.EdgeHealthProbe;
import com.orbit.server.domain.edge.service.config.EdgeHealthCheckProperties;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EdgeHealthCheckSchedulerTest {

    private static final Duration INTERVAL = Duration.ofMillis(20);
    private static final Edge SEOUL =
            new Edge("edge-seoul", "서울", URI.create("http://cdn.test:30081"), new Coordinates(37.5665, 126.9780));

    private final AtomicInteger started = new AtomicInteger();
    private final AtomicInteger checks = new AtomicInteger();
    private final AtomicBoolean holdCheck = new AtomicBoolean();
    private final Set<String> threadNames = ConcurrentHashMap.newKeySet();
    private final EdgeHealthCheckScheduler scheduler = schedulerCountingChecks();

    @AfterEach
    void stopScheduler() {
        holdCheck.set(false);
        scheduler.stop();
    }

    @Test
    @DisplayName("시작하면 설정한 주기로 Edge 를 반복해서 확인한다")
    void checksRepeatedlyAfterStart() {
        scheduler.start();

        await().atMost(Duration.ofSeconds(2)).until(() -> checks.get() >= 3);
        assertThat(scheduler.isRunning()).isTrue();
    }

    // 기본 스케줄러를 쓰면 응답 없는 Edge 를 기다리는 동안 대시보드 SSE 조회·keep-alive 가 함께 멈춘다
    @Test
    @DisplayName("Spring 기본 스케줄러가 아닌 헬스체크 전용 스레드에서 확인한다")
    void checksOnDedicatedThread() {
        scheduler.start();

        await().atMost(Duration.ofSeconds(2)).until(() -> checks.get() >= 1);
        assertThat(threadNames).allMatch(name -> name.startsWith(EdgeHealthCheckScheduler.THREAD_NAME_PREFIX));
    }

    // 멈출 때 진행 중인 확인은 기다리지 않으므로 그 1회는 멈춘 뒤에 끝날 수 있다. 멈추는 순간 확인이 돌고 있게 만들어
    // 그 1회만 끝나고 다음 주기는 돌지 않는지 본다
    @Test
    @DisplayName("멈추면 진행 중이던 확인만 끝나고 더 이상 확인하지 않는다")
    void stopsChecking() throws InterruptedException {
        scheduler.start();
        await().atMost(Duration.ofSeconds(2)).until(() -> checks.get() >= 1);
        holdCheck.set(true);
        int startedBeforeHold = started.get();
        await().atMost(Duration.ofSeconds(2)).until(() -> started.get() > startedBeforeHold);

        scheduler.stop();
        int checksAtStop = checks.get();
        holdCheck.set(false);
        Thread.sleep(INTERVAL.multipliedBy(5));

        assertThat(scheduler.isRunning()).isFalse();
        assertThat(checks.get()).isEqualTo(checksAtStop + 1);
    }

    private EdgeHealthCheckScheduler schedulerCountingChecks() {
        EdgeCatalog catalog = () -> new Edges(List.of(SEOUL), "edge-seoul");
        EdgeHealthCheckProperties properties = new EdgeHealthCheckProperties(INTERVAL, 3);
        // 멈출 때 스케줄러가 스레드를 인터럽트하므로, 잡아 둔 확인이 인터럽트로 먼저 끝나지 않도록 대기 대신 돌며 기다린다
        EdgeHealthProbe countingProbe = edge -> {
            threadNames.add(Thread.currentThread().getName());
            started.incrementAndGet();
            while (holdCheck.get()) {
                Thread.onSpinWait();
            }
            checks.incrementAndGet();
            return true;
        };
        EdgeHealthBoard board = new EdgeHealthBoard(catalog, properties);
        return new EdgeHealthCheckScheduler(new EdgeHealthCheckService(catalog, countingProbe, board), properties);
    }
}
