package com.orbit.server.domain.campaign.service.config;

import com.github.benmanes.caffeine.cache.Ticker;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 체크인 대상 판정 캐시 설정을 읽는다. {@code global} 은 {@code domain} 타입에 의존할 수 없으므로 설정을 쓰는 컨텍스트에 둔다. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TargetingCacheProperties.class)
class TargetingCacheConfig {

    // 만료를 재는 시계. 테스트가 기다리지 않고 시간을 넘길 수 있도록 빈으로 둔다
    @Bean
    Ticker targetingCacheTicker() {
        return Ticker.systemTicker();
    }
}
