package com.orbit.server.domain.monitoring.service.scheduler;

import com.orbit.server.domain.monitoring.service.CampaignRolloutJudgeService;
import com.orbit.server.domain.monitoring.service.config.RolloutJudgeProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/**
 * 카나리 자동 판정을 전용 스레드 하나에서 주기적으로 돌린다. Pod 마다 돌고, 한 번만 반영되게 하는 것은 판정 쪽의 행 잠금이다. (#193)
 *
 * <p>Spring 기본 스케줄러는 스레드가 하나라 대시보드 SSE 조회·keep-alive 와 함께 쓴다. 판정은 캠페인마다 결과 보고를 모두 읽어 오래 걸릴 수
 * 있으므로 SSE 가 멈추지 않도록 따로 돌린다. 전용 스케줄러를 빈으로 등록하면 Spring Boot 가 기본 스케줄러를 만들지 않고 다른 주기 작업까지 이
 * 스케줄러로 옮겨 가므로, 빈이 아니라 여기서 직접 만들고 수명을 관리한다. (Edge 헬스체크 스케줄러와 같은 구성)
 */
@Component
class RolloutJudgeScheduler implements SmartLifecycle {

    static final String THREAD_NAME_PREFIX = "rollout-judge-";

    private final CampaignRolloutJudgeService judgeService;
    private final RolloutJudgeProperties properties;
    private ThreadPoolTaskScheduler scheduler;
    // 판정 스레드가 읽으므로 volatile 로 둔다
    private volatile boolean stopping;

    RolloutJudgeScheduler(CampaignRolloutJudgeService judgeService, RolloutJudgeProperties properties) {
        this.judgeService = judgeService;
        this.properties = properties;
    }

    // 판정이 주기보다 오래 걸려도 겹쳐 돌지 않도록 이전 판정이 끝난 뒤부터 간격을 센다.
    // 첫 판정도 한 주기 뒤에 돌린다. 롤링 배포로 Pod 가 차례로 뜰 때마다 기동 직후의 DB 부하에 판정이 겹치지 않게 한다
    @Override
    public void start() {
        stopping = false;
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix(THREAD_NAME_PREFIX);
        scheduler.initialize();
        scheduler.scheduleWithFixedDelay(
                () -> judgeService.judgeAll(() -> stopping),
                scheduler.getClock().instant().plus(properties.interval()),
                properties.interval());
    }

    // 종료 중에는 진행 중인 판정을 기다리지 않는다. 끝내지 못한 판정은 트랜잭션이 되돌려지고, 다른 Pod 나 다음 기동의 주기에 다시 판정된다.
    // 스레드를 끊기 전에 종료 중임을 먼저 알려, 끊긴 판정을 판정 쪽이 장애로 세지 않게 한다
    @Override
    public void stop() {
        if (scheduler == null) {
            return;
        }
        stopping = true;
        scheduler.shutdown();
        scheduler = null;
    }

    @Override
    public boolean isRunning() {
        return scheduler != null;
    }
}
