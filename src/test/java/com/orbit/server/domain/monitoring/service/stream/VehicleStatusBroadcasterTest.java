package com.orbit.server.domain.monitoring.service.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.orbit.server.domain.monitoring.dto.projection.VehicleStatus;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusChanges;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusFixture;
import com.orbit.server.domain.monitoring.service.VehicleStatusQueryService;
import com.orbit.server.domain.monitoring.service.config.DashboardStreamProperties;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

class VehicleStatusBroadcasterTest {

    private static final Duration OVERLAP = Duration.ofSeconds(10);
    private static final DashboardStreamProperties PROPERTIES =
            new DashboardStreamProperties(Duration.ofSeconds(1), Duration.ofSeconds(15), OVERLAP);
    private static final Instant STARTED_AT = Instant.parse("2026-10-01T12:00:00Z");
    private static final Instant FIRST_AS_OF = Instant.parse("2026-10-01T12:00:01Z");
    private static final Instant SECOND_AS_OF = Instant.parse("2026-10-01T12:00:02Z");
    private static final VehicleStatus VEHICLE = VehicleStatusFixture.withoutResult("vehicle-001", FIRST_AS_OF);

    private final VehicleStatusQueryService query = mock(VehicleStatusQueryService.class);
    private final VehicleStatusSubscribers subscribers = mock(VehicleStatusSubscribers.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final VehicleStatusBroadcaster broadcaster = new VehicleStatusBroadcaster(
            query, subscribers, PROPERTIES, Clock.fixed(STARTED_AT, ZoneOffset.UTC), registry);

    @Test
    @DisplayName("MONITORING-POL-001: 연결 수와 관계없이 주기마다 변경분을 한 번만 조회한다")
    void queriesOncePerPeriodRegardlessOfSubscribers() {
        VehicleStatusSubscribers realSubscribers =
                new VehicleStatusSubscribers(JsonMapper.builder().build(), Runnable::run);
        List.of(new SseEmitter(), new SseEmitter(), new SseEmitter()).forEach(realSubscribers::add);
        VehicleStatusBroadcaster sharedBroadcaster = new VehicleStatusBroadcaster(
                query, realSubscribers, PROPERTIES, Clock.fixed(STARTED_AT, ZoneOffset.UTC), registry);
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF, VEHICLE), changes(SECOND_AS_OF));

        sharedBroadcaster.broadcastChanges();
        sharedBroadcaster.broadcastChanges();

        verify(query, times(2)).getChangesSince(any());
    }

    @Test
    @DisplayName("MONITORING-POL-001: 첫 주기는 시작 시각보다 겹침 시간만큼 앞선 시각부터 조회한다")
    void firstPeriodQueriesFromStartMinusOverlap() {
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF));

        broadcaster.broadcastChanges();

        verify(query).getChangesSince(STARTED_AT.minus(OVERLAP));
    }

    @Test
    @DisplayName("MONITORING-POL-001: 다음 주기는 이전 기준 시각보다 겹침 시간만큼 앞선 시각부터 조회한다")
    void nextPeriodQueriesFromPreviousAsOfMinusOverlap() {
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF), changes(SECOND_AS_OF));

        broadcaster.broadcastChanges();
        broadcaster.broadcastChanges();

        verify(query).getChangesSince(FIRST_AS_OF.minus(OVERLAP));
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 변경이 있으면 구독자 전체에 보낸다")
    void broadcastsChanges() {
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF, VEHICLE));

        broadcaster.broadcastChanges();

        verify(subscribers).broadcast(changes(FIRST_AS_OF, VEHICLE));
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 변경이 없으면 보내지 않는다")
    void doesNotBroadcastWithoutChanges() {
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF));

        broadcaster.broadcastChanges();

        verify(subscribers, never()).broadcast(any());
    }

    @Test
    @DisplayName("MONITORING-POL-001: 겹침 조회로 다시 잡힌 상태는 다시 보내지 않는다")
    void doesNotBroadcastOverlappedStatusAgain() {
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF, VEHICLE), changes(SECOND_AS_OF, VEHICLE));

        broadcaster.broadcastChanges();
        broadcaster.broadcastChanges();

        verify(subscribers, times(1)).broadcast(any());
    }

    @Test
    @DisplayName("MONITORING-POL-001: 조회가 실패하면 다음 주기에 같은 구간부터 다시 조회한다")
    void retriesSameRangeAfterQueryFailure() {
        given(query.getChangesSince(any()))
                .willThrow(new IllegalStateException("db down"))
                .willReturn(changes(FIRST_AS_OF));

        // 스케줄러는 예외를 기록하고 다음 주기를 돌린다
        assertThatThrownBy(broadcaster::broadcastChanges).isInstanceOf(IllegalStateException.class);
        broadcaster.broadcastChanges();

        verify(query, times(2)).getChangesSince(STARTED_AT.minus(OVERLAP));
    }

    @Test
    @DisplayName("MONITORING-POL-001: 연결된 대시보드가 없으면 변경분을 조회하지 않는다")
    void skipsQueryWithoutSubscribers() {
        given(subscribers.isEmpty()).willReturn(true);

        broadcaster.broadcastChanges();

        verifyNoInteractions(query);
        verify(subscribers, never()).broadcast(any());
    }

    @Test
    @DisplayName("MONITORING-POL-001: 구독자 없이 건너뛴 뒤에는 마지막으로 건너뛴 시각보다 겹침 시간만큼 앞선 시각부터 조회한다")
    void queriesFromLastSkipMinusOverlapAfterIdle() {
        Instant idleAt = Instant.parse("2026-10-01T13:00:00Z");
        Clock clock = mock(Clock.class);
        given(clock.instant()).willReturn(STARTED_AT, idleAt);
        VehicleStatusBroadcaster idleBroadcaster =
                new VehicleStatusBroadcaster(query, subscribers, PROPERTIES, clock, registry);
        given(subscribers.isEmpty()).willReturn(true, false);
        given(query.getChangesSince(any())).willReturn(changes(SECOND_AS_OF));

        idleBroadcaster.broadcastChanges();
        idleBroadcaster.broadcastChanges();

        verify(query).getChangesSince(idleAt.minus(OVERLAP));
    }

    @Test
    @DisplayName("변경분을 조회한 주기마다 소요 시간을 한 번씩 기록한다")
    void recordsPollDurationPerQuery() {
        given(query.getChangesSince(any())).willReturn(changes(FIRST_AS_OF, VEHICLE), changes(SECOND_AS_OF));

        broadcaster.broadcastChanges();
        broadcaster.broadcastChanges();

        assertThat(pollTimer().count()).isEqualTo(2);
    }

    @Test
    @DisplayName("구독자가 없어 건너뛴 주기는 소요 시간을 기록하지 않는다")
    void doesNotRecordSkippedPoll() {
        given(subscribers.isEmpty()).willReturn(true);

        broadcaster.broadcastChanges();

        assertThat(pollTimer().count()).isZero();
    }

    @Test
    @DisplayName("조회가 실패한 주기도 소요 시간을 기록한다")
    void recordsFailedPoll() {
        given(query.getChangesSince(any())).willThrow(new IllegalStateException("db down"));

        assertThatThrownBy(broadcaster::broadcastChanges).isInstanceOf(IllegalStateException.class);

        assertThat(pollTimer().count()).isEqualTo(1);
    }

    private Timer pollTimer() {
        return registry.get(VehicleStatusBroadcaster.POLL_TIMER).timer();
    }

    private VehicleStatusChanges changes(Instant asOf, VehicleStatus... statuses) {
        return new VehicleStatusChanges(asOf, List.of(statuses));
    }
}
