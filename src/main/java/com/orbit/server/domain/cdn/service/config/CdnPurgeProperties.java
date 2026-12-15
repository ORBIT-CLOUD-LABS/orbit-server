package com.orbit.server.domain.cdn.service.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * CDN 퍼지 기록 정리 설정. (#269)
 *
 * <p>보관 기간은 Edge 캐시가 받지 않은 파일을 지우는 기간({@code CACHE_INACTIVE})에 맞춘다. 그보다 오래 연결이 끊겼던 Edge Pod 는 그 사이의
 * 퍼지를 받지 못한다. 기간이나 주기가 0 이하면 기록을 바로 지우거나 스케줄러가 쉬지 않고 돌므로 앱을 띄우지 않는다.
 *
 * @param retention 퍼지 기록을 남겨 두는 기간. 환경 변수 {@code CDN_PURGE_RETENTION} 로 바꾼다
 * @param cleanupInterval 오래된 기록을 지우는 주기. 환경 변수 {@code CDN_PURGE_CLEANUP_INTERVAL} 로 바꾼다
 */
@Validated
@ConfigurationProperties("orbit.cdn.purge")
public record CdnPurgeProperties(
        @NotNull @DurationMin(millis = 1) Duration retention,
        @NotNull @DurationMin(millis = 1) Duration cleanupInterval) {}
