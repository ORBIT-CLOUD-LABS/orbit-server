package com.orbit.server.domain.monitoring.service.stream;

import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusChanges;
import com.orbit.server.domain.monitoring.dto.response.VehicleStatusResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * 이 pod 에 연결된 대시보드 SSE 구독자 목록. 변경분 조회는 pod 당 한 번만 하고 그 결과를 여기 모인 연결 전체에 보낸다.
 * (MONITORING-REQ-001 / MONITORING-POL-001)
 *
 * <p>보내기는 연결마다 따로 돌아 이 클래스의 메서드는 전송을 기다리지 않는다. 스케줄러 스레드가 이벤트를 넣는 동안 요청 스레드가
 * 연결을 더하고 빼므로 동시성 맵에 담는다.
 */
@Slf4j
@Component
public class VehicleStatusSubscribers {

    private static final String VEHICLES_EVENT = "vehicles";
    private static final String KEEP_ALIVE_COMMENT = "keep-alive";
    private static final String SENDER_THREAD_PREFIX = "dashboard-sse-";

    private final Map<SseEmitter, DashboardConnection> connections = new ConcurrentHashMap<>();
    private final JsonMapper jsonMapper;
    private final Executor senderExecutor;

    /**
     * @param jsonMapper 변경분을 JSON 으로 만들 매퍼. 스냅샷 REST 응답과 같은 형식이 되도록 MVC 가 쓰는 빈을 받는다
     */
    // 전송은 대부분 상대가 읽기를 기다리는 시간이라, 연결 수만큼 플랫폼 스레드를 두지 않고 가상 스레드에서 돌린다
    @Autowired
    public VehicleStatusSubscribers(JsonMapper jsonMapper) {
        this(jsonMapper, new VirtualThreadTaskExecutor(SENDER_THREAD_PREFIX));
    }

    /**
     * @param jsonMapper 변경분을 JSON 으로 만들 매퍼
     * @param senderExecutor 연결마다 이벤트를 보낼 작업을 돌릴 실행기. 테스트는 호출한 스레드에서 바로 돌리는 실행기를 넘긴다
     */
    VehicleStatusSubscribers(JsonMapper jsonMapper, Executor senderExecutor) {
        this.jsonMapper = jsonMapper;
        this.senderExecutor = senderExecutor;
    }

    /**
     * 연결을 구독자로 더한다. 연결이 끝나거나 시간이 다 되거나 오류가 나면 목록에서 뺀다.
     *
     * @param emitter 대시보드와 연결된 SSE
     */
    public void add(SseEmitter emitter) {
        emitter.onCompletion(() -> remove(emitter));
        emitter.onTimeout(() -> remove(emitter));
        emitter.onError(error -> remove(emitter));
        connections.put(emitter, new DashboardConnection(emitter, senderExecutor, () -> disconnect(emitter)));
        log.info("대시보드 SSE 가 연결되었습니다: 이 pod 연결 수={}", connections.size());
    }

    /**
     * 연결을 구독자에서 빼고 아직 보내지 않은 이벤트를 버린다. 연결이 시작되기 전에 실패해 종료 콜백이 오지 않는 경우에도 쓴다.
     *
     * @param emitter 뺄 연결
     */
    public void remove(SseEmitter emitter) {
        // 목록에서 빼는 일은 연결을 닫을 때 부르는 정리 작업이 맡는다
        DashboardConnection connection = connections.get(emitter);
        if (connection != null) {
            connection.close();
        }
    }

    // 연결을 닫는 정리 작업은 연결마다 한 번만 돌므로, 완료·시간 초과·오류·전송 실패 중 무엇으로 끊겨도 해제 로그는 한 번 남는다.
    // 대시보드는 몇 개뿐이라 INFO 로 남겨도 로그가 많지 않다
    private void disconnect(SseEmitter emitter) {
        connections.remove(emitter);
        log.info("대시보드 SSE 연결이 끊겼습니다: 이 pod 연결 수={}", connections.size());
    }

    /** @return 이 pod 에 연결된 대시보드가 없으면 true */
    public boolean isEmpty() {
        return connections.isEmpty();
    }

    /** @return 이 pod 에 연결된 대시보드 수 */
    int size() {
        return connections.size();
    }

    /**
     * 변경분을 한 연결에만 {@code event: vehicles} 로 보낸다. 재연결한 대시보드가 놓친 변경분을 따라잡을 때 쓴다.
     *
     * @param emitter 받을 연결. 이미 빠진 연결이면 보내지 않는다
     * @param changes 보낼 변경분
     */
    public void sendTo(SseEmitter emitter, VehicleStatusChanges changes) {
        DashboardConnection connection = connections.get(emitter);
        if (connection != null) {
            connection.enqueue(vehiclesEvent(changes.asOf(), toJson(changes)));
        }
    }

    /**
     * 변경분을 모든 구독자에게 {@code event: vehicles} 로 보낸다. 이벤트 id 는 변경분의 기준 시각이라 재연결 때 {@code Last-Event-ID}
     * 로 돌아온다.
     *
     * @param changes 보낼 변경분
     */
    public void broadcast(VehicleStatusChanges changes) {
        // 연결마다 emitter 가 직렬화하면 같은 변경분을 대시보드 수만큼 JSON 으로 만들므로 여기서 한 번만 만든다.
        // 이벤트 빌더는 만들 때 내용을 덧붙여 바꾸므로 연결마다 새로 만들고, 만든 JSON 은 함께 쓴다
        byte[] vehicles = toJson(changes);
        connections.values().forEach(connection -> connection.enqueue(vehiclesEvent(changes.asOf(), vehicles)));
    }

    /** 프록시·로드밸런서가 유휴 연결을 끊지 않도록 모든 구독자에게 {@code : keep-alive} 주석을 보낸다. */
    public void sendKeepAlive() {
        connections
                .values()
                .forEach(connection -> connection.enqueue(SseEmitter.event().comment(KEEP_ALIVE_COMMENT)));
    }

    // 스냅샷과 같은 응답 타입으로 만들어, 조회 결과에 필드가 늘어도 SSE 에만 새어 나가지 않게 한다.
    // 문자열로 넘기면 MVC 문자열 컨버터가 SSE 응답 헤더(text/event-stream, charset 없음)를 보고 ISO-8859-1 로 써 한글이 깨지므로
    // UTF-8 바이트로 만들어 바이트 컨버터가 그대로 쓰게 한다
    private byte[] toJson(VehicleStatusChanges changes) {
        List<VehicleStatusResponse> vehicles =
                changes.vehicles().stream().map(VehicleStatusResponse::from).toList();
        return jsonMapper.writeValueAsBytes(vehicles);
    }

    private SseEventBuilder vehiclesEvent(Instant asOf, byte[] vehiclesJson) {
        return SseEmitter.event()
                .name(VEHICLES_EVENT)
                .id(asOf.toString())
                .data(vehiclesJson, MediaType.APPLICATION_JSON);
    }
}
