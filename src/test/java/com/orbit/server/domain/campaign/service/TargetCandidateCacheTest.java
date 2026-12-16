package com.orbit.server.domain.campaign.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.github.benmanes.caffeine.cache.Ticker;
import com.orbit.server.domain.campaign.domain.TargetCampaign;
import com.orbit.server.domain.campaign.domain.TargetCandidate;
import com.orbit.server.domain.campaign.domain.TargetingRule;
import com.orbit.server.domain.campaign.service.config.TargetingCacheProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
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
    private static final Duration MAX_AGE = Duration.ofSeconds(10);
    private static final String MODEL = "model-a";
    private static final int CONCURRENT_CHECK_INS = 16;
    private static final List<TargetCandidate> BEFORE = List.of(candidateOf(1L));
    private static final List<TargetCandidate> AFTER = List.of(candidateOf(2L));

    private final AtomicLong nanos = new AtomicLong();
    private final Ticker ticker = nanos::get;
    private final AtomicInteger loads = new AtomicInteger();
    // 별도 스레드에서 도는 갱신을 테스트가 정한 순간에 돌린다
    private final Queue<Runnable> refreshes = new ArrayDeque<>();
    private final TargetCandidateLoader loader = mock(TargetCandidateLoader.class);
    private final TargetCandidateCache cache = cacheOf(new TargetingCacheProperties(TTL, MAX_AGE));

    @Test
    @DisplayName("#273: 보관 시간 안에는 다시 읽지 않는다")
    void doesNotReloadWithinTtl() {
        loadsInOrder(BEFORE);

        cache.get(MODEL);
        advance(TTL.minusNanos(1));

        assertThat(cache.get(MODEL)).isEqualTo(BEFORE);
        assertThat(loads).hasValue(1);
    }

    @Test
    @DisplayName("#273: 보관 시간이 지난 첫 체크인은 이전 값으로 판정하고 다시 읽은 값은 다음 체크인부터 쓴다")
    void servesPreviousValueWhileReloadingAfterTtl() {
        loadsInOrder(BEFORE, AFTER);
        cache.get(MODEL);
        advance(TTL.plusNanos(1));

        assertThat(cache.get(MODEL)).isEqualTo(BEFORE);
        runRefreshes();
        assertThat(cache.get(MODEL)).isEqualTo(AFTER);
        assertThat(loads).hasValue(2);
    }

    // 과부하로 다시 읽지 못해도 체크인이 대상 판정 때문에 DB 를 기다리거나 실패하지 않게 한다
    @Test
    @DisplayName("#273: 다시 읽다가 실패하면 상한까지 이전 값을 쓴다")
    void keepsPreviousValueWhenReloadFails() {
        when(loader.load(anyString())).thenAnswer(invocation -> {
            if (loads.incrementAndGet() == 1) {
                return BEFORE;
            }
            throw new IllegalStateException("DB 를 쓸 수 없음");
        });
        cache.get(MODEL);

        advance(TTL.plusNanos(1));
        assertThat(cache.get(MODEL)).isEqualTo(BEFORE);
        runRefreshes();
        // 처음 읽은 뒤 상한 1ns 전
        advance(MAX_AGE.minus(TTL).minusNanos(2));
        assertThat(cache.get(MODEL)).isEqualTo(BEFORE);
        runRefreshes();

        advance(Duration.ofNanos(1));
        assertThatThrownBy(() -> cache.get(MODEL)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("#273: 차종마다 따로 보관한다")
    void keepsCandidatesPerModel() {
        loadsInOrder(BEFORE, AFTER);

        assertThat(cache.get(MODEL)).isEqualTo(BEFORE);
        assertThat(cache.get("model-b")).isEqualTo(AFTER);
    }

    // 캐시가 빈 Pod 에 체크인이 몰려도 DB 를 한 번만 읽어야 커넥션 풀이 바닥나지 않는다
    @Test
    @DisplayName("#273: 처음 채울 때 같은 차종을 동시에 물으면 한 요청만 읽고 나머지는 그 결과를 받는다")
    void loadsOnceForConcurrentRequests() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(loader.load(anyString())).thenAnswer(invocation -> {
            loads.incrementAndGet();
            loading.countDown();
            release.await(5, TimeUnit.SECONDS);
            return BEFORE;
        });
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_CHECK_INS);
        try {
            List<Future<List<TargetCandidate>>> results = IntStream.range(0, CONCURRENT_CHECK_INS)
                    .mapToObj(index -> executor.submit(() -> cache.get(MODEL)))
                    .toList();
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();

            for (Future<List<TargetCandidate>> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(BEFORE);
            }
            assertThat(loads).hasValue(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("#273: 처음 읽다가 실패하면 보관하지 않아 다음 요청이 다시 읽는다")
    void doesNotKeepFailedFirstLoad() {
        when(loader.load(anyString())).thenAnswer(invocation -> {
            if (loads.incrementAndGet() == 1) {
                throw new IllegalStateException("DB 를 쓸 수 없음");
            }
            return BEFORE;
        });

        assertThatThrownBy(() -> cache.get(MODEL)).isInstanceOf(IllegalStateException.class);
        assertThat(cache.get(MODEL)).isEqualTo(BEFORE);
    }

    @Test
    @DisplayName("#273: 보관 시간이 0 이면 매번 읽는다")
    void loadsEveryTimeWhenDisabled() {
        loadsInOrder(BEFORE, AFTER);
        TargetCandidateCache disabled = cacheOf(new TargetingCacheProperties(Duration.ZERO, Duration.ZERO));

        assertThat(disabled.get(MODEL)).isEqualTo(BEFORE);
        assertThat(disabled.get(MODEL)).isEqualTo(AFTER);
    }

    @Test
    @DisplayName("#273: 상한이 보관 시간보다 짧으면 설정을 받지 않는다")
    void rejectsMaxAgeShorterThanTtl() {
        assertThatThrownBy(() -> new TargetingCacheProperties(TTL, TTL.minusNanos(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private TargetCandidateCache cacheOf(TargetingCacheProperties properties) {
        return new TargetCandidateCache(properties, loader, ticker, new SimpleMeterRegistry(), refreshes::add);
    }

    private void runRefreshes() {
        while (!refreshes.isEmpty()) {
            refreshes.remove().run();
        }
    }

    @SafeVarargs
    private void loadsInOrder(List<TargetCandidate>... values) {
        Queue<List<TargetCandidate>> remaining = new ArrayDeque<>(List.of(values));
        when(loader.load(anyString())).thenAnswer(invocation -> {
            loads.incrementAndGet();
            return remaining.remove();
        });
    }

    private void advance(Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    private static TargetCandidate candidateOf(Long campaignId) {
        TargetingRule rule = mock(TargetingRule.class);
        return new TargetCandidate(rule, TargetCampaign.of(campaignId, "1.0.1"));
    }
}
