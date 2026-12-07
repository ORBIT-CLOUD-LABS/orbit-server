package com.orbit.server.global.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class CdnEdgePropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(PropertiesConfig.class);

    @Test
    @DisplayName("#209: 설정한 Edge 토큰을 읽는다")
    void bindsCdnEdgeToken() {
        contextRunner
                .withPropertyValues("orbit.cdn-edge.token=secret-token")
                .run(context -> assertThat(
                                context.getBean(CdnEdgeProperties.class).token())
                        .isEqualTo("secret-token"));
    }

    @Test
    @DisplayName("#209: Edge 토큰이 없으면 앱을 띄우지 않는다")
    void failsWithoutCdnEdgeToken() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("#209: Edge 토큰이 공백이면 앱을 띄우지 않는다")
    void failsWithBlankCdnEdgeToken() {
        contextRunner
                .withPropertyValues("orbit.cdn-edge.token= ")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("#209: application.yml 을 읽을 때 CDN_EDGE_TOKEN 환경 변수가 없으면 앱을 띄우지 않는다")
    void failsWithoutCdnEdgeTokenEnvironment() {
        assumeTrue(System.getenv("CDN_EDGE_TOKEN") == null, "CDN_EDGE_TOKEN 이 설정된 환경에서는 확인할 수 없다");

        contextRunner
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("#209: 문자열로 바꿔도 Edge 토큰을 드러내지 않는다")
    void hidesTokenInToString() {
        assertThat(new CdnEdgeProperties("secret-token").toString()).doesNotContain("secret-token");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CdnEdgeProperties.class)
    static class PropertiesConfig {}
}
