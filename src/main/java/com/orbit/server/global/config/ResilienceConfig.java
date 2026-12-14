package com.orbit.server.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

/** 메서드의 {@code @Retryable} 을 켠다. 무엇을 언제 다시 시도할지는 메서드를 가진 컨텍스트가 정한다. */
@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
class ResilienceConfig {}
