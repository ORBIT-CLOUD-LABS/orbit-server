package com.orbit.server.domain.campaign.service;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import com.orbit.server.domain.campaign.domain.TargetCandidate;
import com.orbit.server.domain.campaign.service.config.TargetingCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 차종별 체크인 대상 후보를 Pod 메모리에 잠깐 둔다. 후보는 캠페인을 등록하거나 상태를 바꿀 때만 바뀌는데 체크인마다 DB 를 여러 번
 * 왕복해 읽으면, 그동안 커넥션을 붙잡아 과부하 때 커넥션 풀이 바닥난다. (#273)
 *
 * <p>보관 시간({@code ttl})이 지난 뒤 처음 온 체크인은 이전 값으로 판정하고, 후보는 별도 스레드가 자체 트랜잭션으로 다시 읽는다.
 * 체크인이 갱신을 기다리지 않아, 단계가 시작되는 순간 체크인이 몰려도 체크인 트랜잭션이 대상 판정 때문에 DB 를 기다리지 않는다. 갱신이
 * 실패하면 이전 값을 계속 쓰다가 다음 체크인 때 다시 갱신한다. 상한({@code max-age})이 지나면 이전 값을 버리고 체크인 안에서 읽는다.
 *
 * <p>Pod 끼리 맞추지 않는다. Pod 마다 따로 갱신하므로 차이는 상한 안으로 묶이고, 매니페스트 발급이 DB 에서 다시 확인해 멈춘 캠페인의
 * 파일은 내주지 않는다.
 *
 * <p>처음 채울 때 같은 차종을 동시에 물으면 한 요청만 읽고 나머지는 그 결과를 기다린다. 갱신도 차종마다 하나만 돈다.
 */
@Component
class TargetCandidateCache {

    private static final String CACHE_NAME = "campaign.target-candidates";

    private final Function<String, List<TargetCandidate>> lookup;

    // 갱신은 차종마다 보관 시간에 한 번이라 드물다. Spring 의 작업 실행기를 함께 쓰지 않도록 Caffeine 기본값(공용 풀)을 쓴다
    @Autowired
    TargetCandidateCache(
            TargetingCacheProperties properties,
            TargetCandidateLoader loader,
            Ticker targetingCacheTicker,
            MeterRegistry registry) {
        this(properties, loader, targetingCacheTicker, registry, ForkJoinPool.commonPool());
    }

    TargetCandidateCache(
            TargetingCacheProperties properties,
            TargetCandidateLoader loader,
            Ticker ticker,
            MeterRegistry registry,
            Executor refreshExecutor) {
        if (!properties.isEnabled()) {
            // 크기 0 캐시는 항목을 비동기로 지워 잠깐 남을 수 있으므로 캐시를 거치지 않고 매번 읽는다
            this.lookup = loader::load;
            return;
        }
        LoadingCache<String, List<TargetCandidate>> cache = Caffeine.newBuilder()
                .refreshAfterWrite(properties.ttl())
                .expireAfterWrite(properties.maxAge())
                .ticker(ticker)
                .executor(refreshExecutor)
                .recordStats()
                .build(loader::load);
        CaffeineCacheMetrics.monitor(registry, cache, CACHE_NAME);
        this.lookup = cache::get;
    }

    /**
     * 차종의 후보를 돌려준다.
     *
     * @param model 차종
     * @return 차종의 후보. 처음 읽다가 실패하면 보관하지 않고 예외를 그대로 던진다
     */
    List<TargetCandidate> get(String model) {
        return lookup.apply(model);
    }
}
