package com.orbit.server.domain.monitoring.service.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import ch.qos.logback.classic.Level;
import com.orbit.server.domain.monitoring.dto.projection.VehicleLastLocation;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatus;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusChanges;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusFixture;
import com.orbit.server.domain.monitoring.dto.projection.VehicleStatusSnapshot;
import com.orbit.server.domain.monitoring.dto.response.VehicleStatusResponse;
import com.orbit.server.domain.monitoring.dto.response.VehicleStatusSnapshotResponse;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

class VehicleStatusSubscribersTest {

    private static final Instant AS_OF = Instant.parse("2026-10-01T12:00:00.123Z");
    private static final VehicleStatus VEHICLE = VehicleStatusFixture.withoutResult("vehicle-001", AS_OF);
    private static final VehicleStatusChanges CHANGES = new VehicleStatusChanges(AS_OF, List.of(VEHICLE));
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final String VEHICLE_JSON =
            JSON_MAPPER.writeValueAsString(List.of(VehicleStatusResponse.from(VEHICLE)));
    private static final String CONNECTED_LOG = "대시보드 SSE 가 연결되었습니다";
    private static final String DISCONNECTED_LOG = "대시보드 SSE 연결이 끊겼습니다";

    // 보내기를 호출한 스레드에서 바로 돌려 이벤트를 넣은 직후 보낸 내용을 확인한다
    private final VehicleStatusSubscribers subscribers = new VehicleStatusSubscribers(JSON_MAPPER, Runnable::run);

    @Test
    @DisplayName("MONITORING-REQ-001: 변경분을 모든 구독자에게 기준 시각을 id 로 한 vehicles 이벤트로 보낸다")
    void broadcastsVehiclesEventToAllSubscribers() {
        RecordingEmitter first = subscribe();
        RecordingEmitter second = subscribe();

        subscribers.broadcast(CHANGES);

        assertThat(List.of(first, second)).allSatisfy(emitter -> {
            assertThat(emitter.texts)
                    .singleElement()
                    .satisfies(text ->
                            assertThat(text).contains("event:vehicles\n", "id:2026-10-01T12:00:00.123Z\n", "data:"));
            assertThat(emitter.json()).containsExactly(VEHICLE_JSON);
        });
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 구독자가 여럿이어도 변경분은 한 번만 직렬화해 같은 JSON 을 보낸다")
    void serializesChangesOnceForAllSubscribers() {
        RecordingEmitter first = subscribe();
        RecordingEmitter second = subscribe();

        subscribers.broadcast(CHANGES);

        assertThat(first.data).singleElement().isSameAs(second.data.getFirst());
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 미리 직렬화한 vehicles 이벤트는 다시 감싸거나 문자셋을 바꾸지 않고 UTF-8 JSON 그대로 내보낸다")
    void writesSerializedVehiclesAsRawUtf8Json() throws Exception {
        VehicleStatus vehicle = VehicleStatusFixture.withoutResult("차량-001", AS_OF);
        SseEmitter emitter = new SseEmitter();
        subscribers.add(emitter);
        subscribers.broadcast(new VehicleStatusChanges(AS_OF, List.of(vehicle)));
        emitter.complete();
        MockMvc mockMvc =
                MockMvcBuilders.standaloneSetup(new EmitterController(emitter)).build();

        MvcResult result = mockMvc.perform(get("/stream").accept(MediaType.TEXT_EVENT_STREAM))
                .andReturn();

        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains(
                        "data:" + JSON_MAPPER.writeValueAsString(List.of(VehicleStatusResponse.from(vehicle))) + "\n");
    }

    @Test
    @DisplayName("MONITORING-REQ-001: vehicles 이벤트는 스냅샷 응답의 차량과 같은 응답 타입·JSON 으로 보낸다")
    void sendsVehiclesInSnapshotResponseFormat() {
        RecordingEmitter emitter = subscribe();
        VehicleStatusSnapshotResponse snapshot =
                VehicleStatusSnapshotResponse.from(new VehicleStatusSnapshot(AS_OF, List.of(VEHICLE)));

        subscribers.broadcast(CHANGES);

        assertThat(emitter.json()).containsExactly(JSON_MAPPER.writeValueAsString(snapshot.vehicles()));
    }

    @Test
    @DisplayName("MONITORING-REQ-001: vehicles 이벤트의 차량은 스냅샷과 같은 형식으로 위치·배정 Edge·다운로드 Edge·업데이트 진행 상태를 담는다")
    void sendsVehicleWithLocationAndEdges() {
        VehicleStatus located = new VehicleStatus(
                "vehicle-001",
                "model-a",
                "1.0.0",
                AS_OF,
                AS_OF,
                7L,
                "FAILED",
                "SIGNATURE_INVALID",
                new VehicleLastLocation(37.5665, 126.978, AS_OF),
                "edge-seoul",
                "edge-daejeon",
                "INSTALLING",
                8L);
        RecordingEmitter emitter = subscribe();

        subscribers.broadcast(new VehicleStatusChanges(AS_OF, List.of(located)));

        assertThat(emitter.json())
                .containsExactly("[{\"vehicleId\":\"vehicle-001\",\"model\":\"model-a\",\"currentVersion\":\"1.0.0\","
                        + "\"lastSeenAt\":\"2026-10-01T12:00:00.123Z\",\"updatedAt\":\"2026-10-01T12:00:00.123Z\","
                        + "\"campaignId\":7,\"lastResult\":\"FAILED\",\"failureReason\":\"SIGNATURE_INVALID\","
                        + "\"location\":{\"latitude\":37.5665,\"longitude\":126.978,"
                        + "\"updatedAt\":\"2026-10-01T12:00:00.123Z\"},"
                        + "\"assignedEdgeId\":\"edge-seoul\",\"downloadedEdgeId\":\"edge-daejeon\","
                        + "\"updateProgress\":\"INSTALLING\",\"progressCampaignId\":8}]");
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 위치·Edge·업데이트 진행 상태가 없는 차량은 vehicles 이벤트에 해당 필드를 null 로 담는다")
    void sendsVehicleWithoutLocationAndEdges() {
        RecordingEmitter emitter = subscribe();

        subscribers.broadcast(CHANGES);

        assertThat(emitter.json())
                .singleElement()
                .asString()
                .contains(
                        "\"location\":null",
                        "\"assignedEdgeId\":null",
                        "\"downloadedEdgeId\":null",
                        "\"updateProgress\":null",
                        "\"progressCampaignId\":null");
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 따라잡을 변경분은 지정한 연결에만 vehicles 이벤트로 보낸다")
    void sendsVehiclesEventToOneSubscriber() {
        RecordingEmitter target = subscribe();
        RecordingEmitter other = subscribe();

        subscribers.sendTo(target, CHANGES);

        assertThat(target.texts)
                .singleElement()
                .satisfies(text -> assertThat(text).contains("event:vehicles\n", "id:2026-10-01T12:00:00.123Z\n"));
        assertThat(target.json()).containsExactly(VEHICLE_JSON);
        assertThat(other.texts).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 뺀 구독자에게는 보내지 않는다")
    void removesSubscriber() {
        RecordingEmitter emitter = subscribe();

        subscribers.remove(emitter);
        subscribers.broadcast(CHANGES);

        assertThat(emitter.texts).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-POL-001: 연결된 대시보드가 없으면 구독자가 없다고 알린다")
    void isEmptyWithoutSubscribers() {
        assertThat(subscribers.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("MONITORING-POL-001: 연결이 모두 끝나면 다시 구독자가 없다고 알린다")
    void isEmptyAfterAllSubscribersLeave() {
        RecordingEmitter emitter = subscribe();
        assertThat(subscribers.isEmpty()).isFalse();

        emitter.completionCallback.run();

        assertThat(subscribers.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 모든 구독자에게 keep-alive 주석을 보낸다")
    void sendsKeepAliveCommentToAllSubscribers() {
        RecordingEmitter first = subscribe();
        RecordingEmitter second = subscribe();

        subscribers.sendKeepAlive();

        assertThat(List.of(first, second))
                .allSatisfy(emitter -> assertThat(emitter.texts).containsExactly(":keep-alive\n\n"));
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 연결이 끝난 구독자에게는 보내지 않는다")
    void removesCompletedSubscriber() {
        RecordingEmitter emitter = subscribe();

        emitter.completionCallback.run();
        subscribers.broadcast(CHANGES);

        assertThat(emitter.texts).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 시간이 다 된 구독자에게는 보내지 않는다")
    void removesTimedOutSubscriber() {
        RecordingEmitter emitter = subscribe();

        emitter.timeoutCallback.run();
        subscribers.broadcast(CHANGES);

        assertThat(emitter.texts).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 오류가 난 구독자에게는 보내지 않는다")
    void removesFailedSubscriber() {
        RecordingEmitter emitter = subscribe();

        emitter.errorCallback.accept(new IOException("broken pipe"));
        subscribers.broadcast(CHANGES);

        assertThat(emitter.texts).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 보내지 못한 구독자는 빼고 다른 구독자에게는 계속 보낸다")
    void removesSubscriberOnSendFailure() {
        RecordingEmitter broken = subscribe();
        broken.failOnSend = true;
        RecordingEmitter healthy = subscribe();

        subscribers.broadcast(CHANGES);
        subscribers.sendKeepAlive();

        assertThat(broken.sendAttempts).isEqualTo(1);
        assertThat(healthy.texts).hasSize(2);
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 한 연결의 전송이 막혀도 다른 구독자에게는 보낸다")
    void slowSubscriberDoesNotBlockOthers() throws InterruptedException {
        VehicleStatusSubscribers concurrent = new VehicleStatusSubscribers(JSON_MAPPER);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch received = new CountDownLatch(1);
        concurrent.add(new BlockingEmitter(release));
        concurrent.add(new SignalingEmitter(received));

        try {
            concurrent.broadcast(CHANGES);

            assertThat(received.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 이벤트를 읽지 않아 대기열이 가득 찬 연결은 끊어 재연결로 따라잡게 한다")
    void closesSubscriberWhenPendingEventsOverflow() {
        List<Runnable> heldTasks = new ArrayList<>();
        VehicleStatusSubscribers holding = new VehicleStatusSubscribers(JSON_MAPPER, heldTasks::add);
        RecordingEmitter stalled = new RecordingEmitter();
        holding.add(stalled);

        for (int i = 0; i <= DashboardConnection.MAX_PENDING_EVENTS; i++) {
            holding.broadcast(CHANGES);
        }
        List.copyOf(heldTasks).forEach(Runnable::run);

        assertThat(holding.isEmpty()).isTrue();
        assertThat(stalled.completed).isTrue();
        assertThat(stalled.texts).isEmpty();
    }

    @Test
    @DisplayName("MONITORING-REQ-001: 한 연결에는 넣은 순서대로 보낸다")
    void sendsInEnqueuedOrder() {
        List<Runnable> heldTasks = new ArrayList<>();
        VehicleStatusSubscribers holding = new VehicleStatusSubscribers(JSON_MAPPER, heldTasks::add);
        RecordingEmitter emitter = new RecordingEmitter();
        holding.add(emitter);

        holding.broadcast(CHANGES);
        holding.sendKeepAlive();
        List.copyOf(heldTasks).forEach(Runnable::run);

        assertThat(emitter.texts).hasSize(2);
        assertThat(emitter.texts.get(0)).contains("event:vehicles\n");
        assertThat(emitter.texts.get(1)).isEqualTo(":keep-alive\n\n");
    }

    @Test
    @DisplayName("#255: 대시보드가 연결되면 이 pod 의 연결 수를 INFO 로 남긴다")
    void logsConnectionAtInfo() {
        subscribe();

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(VehicleStatusSubscribers.class)) {
            subscribe();

            assertThat(logs.levelOf(CONNECTED_LOG)).isEqualTo(Level.INFO);
            assertThat(logs.formattedMessageOf(CONNECTED_LOG)).endsWith("연결 수=2");
        }
    }

    @Test
    @DisplayName("#255: 종료 콜백이 여러 번 와도 연결 해제는 남은 연결 수와 함께 INFO 로 한 번만 남긴다")
    void logsDisconnectionOnceAtInfo() {
        RecordingEmitter emitter = subscribe();
        subscribe();

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(VehicleStatusSubscribers.class)) {
            emitter.errorCallback.accept(new IOException("broken pipe"));
            emitter.completionCallback.run();
            subscribers.remove(emitter);

            assertThat(logs.levelOf(DISCONNECTED_LOG)).isEqualTo(Level.INFO);
            assertThat(logs.formattedMessageOf(DISCONNECTED_LOG)).endsWith("연결 수=1");
        }
    }

    @Test
    @DisplayName("#255: 보내지 못해 구독자에서 뺀 연결도 해제로 남긴다")
    void logsDisconnectionOnSendFailure() {
        RecordingEmitter broken = subscribe();
        broken.failOnSend = true;

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(VehicleStatusSubscribers.class)) {
            subscribers.broadcast(CHANGES);

            assertThat(logs.formattedMessageOf(DISCONNECTED_LOG)).endsWith("연결 수=0");
        }
    }

    private RecordingEmitter subscribe() {
        RecordingEmitter emitter = new RecordingEmitter();
        subscribers.add(emitter);
        return emitter;
    }

    // 실제 MVC 가 SSE 이벤트를 응답에 쓰는 경로(메시지 컨버터 선택·문자셋)를 거치도록 연결을 그대로 돌려준다
    @RestController
    static class EmitterController {

        private final SseEmitter emitter;

        EmitterController(SseEmitter emitter) {
            this.emitter = emitter;
        }

        @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        public SseEmitter stream() {
            return emitter;
        }
    }

    // 상대가 읽지 않아 TCP 버퍼가 찬 연결처럼 풀어 줄 때까지 보내기가 막힌다
    private static class BlockingEmitter extends SseEmitter {

        private final CountDownLatch release;

        private BlockingEmitter(CountDownLatch release) {
            this.release = release;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", e);
            }
        }
    }

    // 이벤트를 받으면 알린다
    private static class SignalingEmitter extends SseEmitter {

        private final CountDownLatch received;

        private SignalingEmitter(CountDownLatch received) {
            this.received = received;
        }

        @Override
        public void send(SseEventBuilder builder) {
            received.countDown();
        }
    }

    // 실제 응답 없이 보낸 내용과 등록한 콜백을 기록한다
    private static class RecordingEmitter extends SseEmitter {

        private final List<String> texts = new ArrayList<>();
        private final List<byte[]> data = new ArrayList<>();
        private Runnable completionCallback;
        private Runnable timeoutCallback;
        private Consumer<Throwable> errorCallback;
        private boolean failOnSend;
        private int sendAttempts;
        private boolean completed;

        @Override
        public void complete() {
            completed = true;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            sendAttempts++;
            if (failOnSend) {
                throw new IOException("broken pipe");
            }
            // 이벤트 틀(event·id·data: 접두어)은 텍스트로, 본문은 JSON 으로 담기므로 미디어 타입으로 나눠 기록한다
            Map<Boolean, List<DataWithMediaType>> parts = builder.build().stream()
                    .collect(Collectors.partitioningBy(part -> MediaType.APPLICATION_JSON.equals(part.getMediaType())));
            texts.add(parts.get(false).stream()
                    .map(part -> (String) part.getData())
                    .collect(Collectors.joining()));
            parts.get(true).stream().map(part -> (byte[]) part.getData()).forEach(data::add);
        }

        // 본문은 응답에 쓰일 UTF-8 바이트로 담기므로 문자열로 풀어 비교한다
        private List<String> json() {
            return data.stream()
                    .map(bytes -> new String(bytes, StandardCharsets.UTF_8))
                    .toList();
        }

        @Override
        public void onCompletion(Runnable callback) {
            completionCallback = callback;
        }

        @Override
        public void onTimeout(Runnable callback) {
            timeoutCallback = callback;
        }

        @Override
        public void onError(Consumer<Throwable> callback) {
            errorCallback = callback;
        }
    }
}
