package com.orbit.server.global.security.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * CDN Edge 가 내부 API(다운로드 차단 목록)를 부를 때 쓰는 토큰 설정. 모든 Edge Pod 가 같은 토큰을 쓴다.
 *
 * <p>토큰이 비어 있으면 Edge 전용 API 가 열린 채로 뜰 수 있으므로 값이 없으면 앱을 띄우지 않는다.
 *
 * @param token Edge 토큰. 환경 변수 {@code CDN_EDGE_TOKEN} 으로 주입한다
 */
@Validated
@ConfigurationProperties("orbit.cdn-edge")
public record CdnEdgeProperties(@NotBlank String token) {

    private static final String MASKED = "CdnEdgeProperties[token=****]";

    // 설정 객체가 로그·디버그 출력에 찍혀도 토큰이 남지 않도록 레코드 기본 toString 을 덮는다
    @Override
    public String toString() {
        return MASKED;
    }
}
