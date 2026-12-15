package com.orbit.server.domain.cdn.service.scheduler;

import com.orbit.server.domain.cdn.service.CdnPurgeService;
import com.orbit.server.domain.cdn.service.config.CdnPurgeProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * 오래된 CDN 퍼지 기록을 주기적으로 지운다. Pod 마다 돌지만 같은 기준으로 지우므로 겹쳐도 결과는 같다. (#269)
 *
 * <p>인덱스로 찾는 짧은 삭제 하나라 전용 스레드를 두지 않고 기본 스케줄러에서 돌린다. {@code @Scheduled} 문자열 대신 여기서 등록해 검증을 거친
 * 설정의 간격을 그대로 쓴다.
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
class CdnPurgeCleanupScheduler implements SchedulingConfigurer {

    private final CdnPurgeService cdnPurgeService;
    private final CdnPurgeProperties properties;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(cdnPurgeService::deleteExpired, properties.cleanupInterval());
    }
}
