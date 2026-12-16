package com.orbit.server.domain.campaign.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import com.orbit.server.domain.campaign.domain.TargetCandidate;
import com.orbit.server.domain.campaign.service.config.TargetingCacheProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TargetCandidateCacheTest {

    private static final Duration TTL = Duration.ofSeconds(2);
    private static final String MODEL = "model-a";
    private static final int CONCURRENT_CHECK_INS = 16;

    private final AtomicLong nanos = new AtomicLong();
    private final Ticker ticker = nanos::get;
    private final AtomicInteger loads = new AtomicInteger();
    private final TargetCandidateCache cache =
            new TargetCandidateCache(new TargetingCacheProperties(TTL), ticker, new SimpleMeterRegistry());

    @Test
    @DisplayName("#273: 보관 시간 안에는 다시 읽지 않고, 지나면 다시 읽는다")
    void reloadsOnlyAfterTtl() {
        cache.get(MODEL, this::load);
        nanos.addAndGet(TTL.minusNanos(1).toNanos());
        cache.get(MODEL, this::load);
        assertThat(loads).hasValue(1);

        nanos.addAndGet(1);
        cache.get(MODEL, this::load);

        assertThat(loads).hasValue(2);
    }

    @Test
    @DisplayName("#273: 차종마다 따로 보관한다")
    void keepsCandidatesPerModel() {
        cache.get(MODEL, this::load);
        cache.get("model-b", this::load);

        assertThat(loads).hasValue(2);
    }

    // 보관 시간이 끝난 순간 체크인이 몰려도 DB 를 한 번만 읽어야 커넥션 풀이 바닥나지 않는다
    @Test
    @DisplayName("#273: 같은 차종을 동시에 물으면 한 요청만 읽고 나머지는 그 결과를 받는다")
    void loadsOnceForConcurrentRequests() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_CHECK_INS);
        try {
            List<Future<List<TargetCandidate>>> results = IntStream.range(0, CONCURRENT_CHECK_INS)
                    .mapToObj(index -> executor.submit(() -> cache.get(MODEL, model -> {
                        loading.countDown();
                        await(release);
                        return load(model);
                    })))
                    .toList();
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();

            for (Future<List<TargetCandidate>> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEmpty();
            }
            assertThat(loads).hasValue(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("#273: 읽다가 실패하면 보관하지 않아 다음 요청이 다시 읽는다")
    void doesNotKeepFailedLoad() {
        assertThatThrownBy(() -> cache.get(MODEL, model -> {
                    throw new IllegalStateException("DB 를 쓸 수 없음");
                }))
                .isInstanceOf(IllegalStateException.class);

        cache.get(MODEL, this::load);

        assertThat(loads).hasValue(1);
    }

    @Test
    @DisplayName("#273: 보관 시간이 0 이면 매번 읽는다")
    void loadsEveryTimeWithoutTtl() {
        TargetCandidateCache disabled = new TargetCandidateCache(
                new TargetingCacheProperties(Duration.ZERO), ticker, new SimpleMeterRegistry());

        disabled.get(MODEL, this::load);
        disabled.get(MODEL, this::load);

        assertThat(loads).hasValue(2);
    }

    private List<TargetCandidate> load(String model) {
        loads.incrementAndGet();
        return List.of();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
