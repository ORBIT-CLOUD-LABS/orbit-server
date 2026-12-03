package com.orbit.server.domain.monitoring.service.stream;

import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusChanges;
import com.orbit.server.domain.monitoring.service.VehicleStatusQueryService;
import com.orbit.server.domain.monitoring.service.config.DashboardStreamProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/**
 * 주기마다 차량 상태 변경분을 한 번 조회해 이 pod 에 연결된 대시보드 전체에 보낸다. (MONITORING-REQ-001 / MONITORING-POL-001)
 *
 * <p>연결마다 조회하면 대시보드 수만큼 DB 부하가 늘어 SSE 를 쓰는 이점이 사라지므로 pod 당 하나의 커서로 한 번만 조회한다. 스케줄러 스레드
 * 하나에서만 호출하므로 커서와 보낸 상태를 동기화하지 않는다.
 */
@Component
public class VehicleStatusBroadcaster {

    static final String POLL_TIMER = "orbit.dashboard.stream.poll";

    private final VehicleStatusQueryService vehicleStatusQueryService;
    private final VehicleStatusSubscribers subscribers;
    private final Duration overlap;
    private final Clock clock;
    private final Timer pollTimer;
    private final SentVehicleStatuses sentStatuses = new SentVehicleStatuses();
    private Instant cursor;

    /**
     * @param vehicleStatusQueryService 변경분 조회
     * @param subscribers 이 pod 에 연결된 대시보드
     * @param properties 겹침 시간 설정
     * @param clock 첫 커서와 구독자가 없을 때의 커서를 정할 시계
     * @param meterRegistry 변경분 조회 1회의 소요 시간을 기록할 레지스트리
     */
    // 첫 커서는 생성자에서 DB 를 부르지 않도록 앱 시각으로 정한다. 시작 전 변경은 대시보드가 스냅샷으로 받으므로 필요 없다.
    // 앱 시계가 DB 보다 앞서 첫 조회가 시작 후 변경을 건너뛰어도, 다음 조회는 첫 조회의 DB 시각에서 겹침 시간만큼 앞당겨 읽는다.
    // 첫 조회는 시작 직후 돌아 그 구간이 시작 시각보다 앞서므로 시작 후 변경을 다시 잡는다
    public VehicleStatusBroadcaster(
            VehicleStatusQueryService vehicleStatusQueryService,
            VehicleStatusSubscribers subscribers,
            DashboardStreamProperties properties,
            Clock clock,
            MeterRegistry meterRegistry) {
        this.vehicleStatusQueryService = vehicleStatusQueryService;
        this.subscribers = subscribers;
        this.overlap = properties.overlap();
        this.clock = clock;
        this.pollTimer = Timer.builder(POLL_TIMER)
                .description("대시보드 SSE 변경분 조회 1회의 소요 시간. 구독자가 없어 건너뛴 주기는 기록하지 않는다")
                .register(meterRegistry);
        this.cursor = clock.instant();
    }

    /**
     * 이전 기준 시각보다 겹침 시간만큼 앞선 시각부터 변경분을 조회해, 아직 보내지 않은 상태가 있을 때만 {@code event: vehicles} 로 보낸다.
     *
     * <p>연결된 대시보드가 없으면 조회하지 않고 커서만 현재 시각으로 옮긴다. 조회가 실패하면 커서를 옮기지 않으므로 다음 주기에 같은
     * 구간부터 다시 조회한다. 조회한 주기는 실패해도 소요 시간을 기록한다.
     */
    // 건너뛴 주기를 기록하지 않아, 연결 수가 0 인 동안 조회 횟수가 늘지 않는 것으로 조회 생략을 확인한다.
    // 보내기는 대기열에 넣기만 하므로, 느린 대시보드가 있어도 소요 시간이 조회 시간 수준에 머물러야 한다
    public void broadcastChanges() {
        if (subscribers.isEmpty()) {
            skipWithoutSubscribers();
            return;
        }
        pollTimer.record(this::broadcastUnsent);
    }

    // updated_at 은 커밋이 아니라 UPDATE 실행 시각이라, 조회 때 커밋 전이던 체크인이 커서보다 이른 updated_at 으로 늦게 커밋될 수 있다.
    // 그래서 커서보다 앞선 구간을 겹쳐 다시 읽고, 겹쳐 다시 잡힌 상태는 보낸 상태로 거른다
    private void broadcastUnsent() {
        Instant since = cursor.minus(overlap);
        VehicleStatusChanges unsent = sentStatuses.keepUnsent(since, vehicleStatusQueryService.getChangesSince(since));
        cursor = unsent.asOf();
        if (unsent.vehicles().isEmpty()) {
            return;
        }
        subscribers.broadcast(unsent);
    }

    // 커서를 그대로 두면 구독자가 다시 생겼을 때 비어 있던 동안 바뀐 차량 전체를 한꺼번에 읽어 보낸다. 새 구독자는 구독 뒤 스냅샷으로
    // 시작하고 재연결은 Last-Event-ID 로 따라잡으므로 비어 있던 동안의 변경은 필요 없다. 첫 커서와 같은 이유로 앱 시각을 써도
    // 다음 조회가 겹침 시간만큼 앞당겨 읽어, 구독자가 생긴 뒤 커밋된 변경을 놓치지 않는다. 단 앱 시계가 DB 시계보다 겹침 시간 이상
    // 앞서지 않는다는 전제다. 첫 커서와 달리 구독자가 비었다 다시 생길 때마다 이 전제에 기댄다
    private void skipWithoutSubscribers() {
        cursor = clock.instant();
    }
}
