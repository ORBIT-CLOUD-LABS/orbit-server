package com.orbit.server.domain.monitoring.service.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 카나리 자동 판정 주기 설정. 판정마다 후보 캠페인의 결과 보고를 모두 읽으므로, 차량 수와 DB 부하에 맞춰 배포 설정으로 바꿀 수 있게 둔다.
 * (#193)
 *
 * <p>주기가 0 이하면 스케줄러가 쉬지 않고 돈다. 그래서 값이 올바르지 않으면 앱을 띄우지 않는다.
 *
 * @param interval 이전 판정이 끝난 뒤 다음 판정까지의 간격. 자동 승격·자동 중단이 반영되기까지 최대 이만큼 늦는다. 환경 변수
 *     {@code CAMPAIGN_ROLLOUT_JUDGE_INTERVAL} 로 바꾼다
 */
@Validated
@ConfigurationProperties("orbit.campaign.rollout.judge")
public record RolloutJudgeProperties(
        @NotNull @DurationMin(millis = 1) Duration interval) {}
