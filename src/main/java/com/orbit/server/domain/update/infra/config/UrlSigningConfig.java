package com.orbit.server.domain.update.infra.config;

import com.orbit.server.domain.update.infra.SecureLinkSigner;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 다운로드 URL 서명 설정을 읽고, 그 비밀 값으로 서명 계산기를 만든다. Edge 목록 설정({@link CdnConfig})과 따로 두어 각 설정을 독립적으로 검증한다. */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(UrlSigningProperties.class)
public class UrlSigningConfig {

    // 키 교체 중 Edge 와 키가 어긋나 403 이 나면 pod 별로 어느 키로 서명하는지 봐야 한다. 키는 시작할 때 읽은 뒤 바뀌지 않으므로 여기서
    // 한 번만 남긴다. 비밀 값은 남기지 않는다
    @Bean
    SecureLinkSigner secureLinkSigner(UrlSigningProperties properties) {
        log.info("다운로드 URL 서명 키를 읽었습니다: keyId={}", properties.keyId());
        return new SecureLinkSigner(properties.secret());
    }
}
