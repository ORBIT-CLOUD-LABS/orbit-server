package com.orbit.server.domain.campaign.service.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 체크인 대상 판정 캐시 설정. (#273)
 *
 * <p>캠페인을 일시 중지·비활성으로 바꾸거나 새로 등록해도 체크인 대상 판정에는 최대 이 시간만큼 늦게 반영된다. 매니페스트 발급은 캐시를
 * 쓰지 않으므로 그 사이에도 멈춘 캠페인의 파일은 내주지 않는다.
 *
 * @param ttl 차종별 후보 캠페인을 Pod 메모리에 두는 시간. 0 이면 캐시하지 않는다. 환경 변수 {@code CAMPAIGN_TARGETING_CACHE_TTL} 로
 *     바꾼다
 */
@Validated
@ConfigurationProperties("orbit.campaign.targeting-cache")
public record TargetingCacheProperties(
        @NotNull @DurationMin(millis = 0) Duration ttl) {}
