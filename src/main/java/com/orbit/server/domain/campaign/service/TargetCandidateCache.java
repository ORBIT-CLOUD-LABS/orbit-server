package com.orbit.server.domain.campaign.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.orbit.server.domain.campaign.domain.TargetCandidate;
import com.orbit.server.domain.campaign.service.config.TargetingCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import java.util.List;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * 차종별 체크인 대상 후보를 Pod 메모리에 잠깐 둔다. 후보는 캠페인을 등록하거나 상태를 바꿀 때만 바뀌는데 체크인마다 DB 를 여러 번
 * 왕복해 읽으면, 그동안 커넥션을 붙잡아 과부하 때 커넥션 풀이 바닥난다. (#273)
 *
 * <p>Pod 끼리 맞추지 않는다. Pod 마다 보관 시간이 지나면 다시 읽으므로 차이는 보관 시간 안으로 묶이고, 매니페스트 발급이 DB 에서 다시
 * 확인해 멈춘 캠페인의 파일은 내주지 않는다.
 *
 * <p>보관 시간이 끝난 차종에 체크인이 몰려도 DB 는 한 요청만 읽고 나머지는 그 결과를 기다린다. 단계가 시작되는 순간 체크인이 몰려 풀이
 * 바닥났던 것을 다시 만들지 않기 위해서다.
 */
@Component
class TargetCandidateCache {

    private static final String CACHE_NAME = "campaign.target-candidates";

    private final Cache<String, List<TargetCandidate>> cache;

    TargetCandidateCache(TargetingCacheProperties properties, Ticker targetingCacheTicker, MeterRegistry registry) {
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(properties.ttl())
                .ticker(targetingCacheTicker)
                .recordStats()
                .build();
        CaffeineCacheMetrics.monitor(registry, cache, CACHE_NAME);
    }

    /**
     * 차종의 후보를 돌려준다. 보관 중이 아니면 읽어서 보관한다. 같은 차종을 다른 요청이 읽고 있으면 그 결과를 기다린다.
     *
     * @param model 차종
     * @param loader 보관 중이 아닐 때 후보를 읽는 함수. 엔티티와 끊긴 값을 돌려줘야 한다
     * @return 차종의 후보. 읽다가 실패하면 보관하지 않고 예외를 그대로 던진다
     */
    // 읽는 동안 같은 해시 칸의 다른 차종 로딩도 기다린다. 차종 수가 적고 보관 시간마다 한 번이라 비동기 캐시로 나누지 않는다
    List<TargetCandidate> get(String model, Function<String, List<TargetCandidate>> loader) {
        return cache.get(model, loader);
    }
}
