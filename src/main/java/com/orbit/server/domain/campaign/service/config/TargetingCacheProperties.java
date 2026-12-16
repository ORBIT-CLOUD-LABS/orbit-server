package com.orbit.server.domain.campaign.service.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 체크인 대상 판정 캐시 설정. (#273)
 *
 * <p>캠페인을 일시 중지·비활성으로 바꾸거나 새로 등록해도 체크인 대상 판정에는 보통 보관 시간과 한 번 다시 읽는 시간만큼, 다시 읽기가
 * 계속 실패하면 최대 상한만큼 늦게 반영된다. 매니페스트 발급은 캐시를 쓰지 않으므로 그 사이에도 멈춘 캠페인의 파일은 내주지 않는다.
 *
 * @param ttl 차종별 후보를 다시 읽기 전까지 쓰는 시간. 지난 뒤 처음 온 체크인은 이전 값으로 판정하고 별도 스레드가 다시 읽는다. 0 이면
 *     캐시하지 않는다. 환경 변수 {@code CAMPAIGN_TARGETING_CACHE_TTL} 로 바꾼다
 * @param maxAge 다시 읽기가 실패해도 이전 값을 쓰는 상한. 지나면 이전 값을 버리고 체크인 안에서 읽는다. 보관 시간 이상이어야 한다. 환경
 *     변수 {@code CAMPAIGN_TARGETING_CACHE_MAX_AGE} 로 바꾼다
 */
@Validated
@ConfigurationProperties("orbit.campaign.targeting-cache")
public record TargetingCacheProperties(
        @NotNull @DurationMin(millis = 0) Duration ttl,
        @NotNull @DurationMin(millis = 0) Duration maxAge) {

    // Caffeine 은 갱신 주기가 만료보다 길면 갱신 없이 만료만 한다. 설정을 잘못 넣어 갱신이 꺼진 채로 뜨지 않게 앱을 띄우지 않는다.
    // 빈 값은 생성 뒤 @NotNull 검증이 막는다
    public TargetingCacheProperties {
        if (ttl != null && maxAge != null && maxAge.compareTo(ttl) < 0) {
            throw new IllegalArgumentException("max-age 는 ttl 이상이어야 합니다: ttl=" + ttl + ", max-age=" + maxAge);
        }
    }

    /**
     * @return 캐시를 쓰면 true. 보관 시간이 0 이면 false
     */
    public boolean isEnabled() {
        return !ttl.isZero();
    }
}
