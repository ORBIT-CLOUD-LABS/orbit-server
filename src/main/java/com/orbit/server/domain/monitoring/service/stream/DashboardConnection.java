package com.orbit.server.domain.monitoring.service.stream;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

/**
 * 대시보드 SSE 연결 하나. 보낼 이벤트를 연결별 대기열에 넣고, 이 연결만의 작업이 차례로 보낸다. (MONITORING-REQ-001)
 *
 * <p>{@code SseEmitter.send} 는 상대가 읽지 않아 TCP 버퍼가 차면 막힌다. 한 스레드에서 모든 연결에 보내면 느린 대시보드 하나가 다른
 * 구독자 전송과 다음 변경분 조회까지 멈추게 하므로, 넣는 쪽은 막히지 않고 연결마다 따로 보낸다.
 */
@Slf4j
class DashboardConnection {

    /** 보내지 못하고 쌓아 둘 수 있는 이벤트 수. 넘으면 연결을 끊는다. */
    // 기본 조회 주기(1초)로 변경이 이어지면 30초 가까이 읽지 못한 연결이다. 쌓인 이벤트를 계속 들고 있지 않고, 끊긴 대시보드가
    // Last-Event-ID 로 재연결해 놓친 변경분을 한 번에 따라잡게 한다
    static final int MAX_PENDING_EVENTS = 30;

    private final SseEmitter emitter;
    private final Executor executor;
    private final Runnable onClose;
    private final BlockingQueue<SseEventBuilder> pending = new ArrayBlockingQueue<>(MAX_PENDING_EVENTS);
    private final AtomicBoolean draining = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * @param emitter 대시보드와 연결된 SSE
     * @param executor 이벤트를 보낼 작업을 돌릴 실행기
     * @param onClose 연결을 닫을 때 한 번 부를 정리 작업
     */
    DashboardConnection(SseEmitter emitter, Executor executor, Runnable onClose) {
        this.emitter = emitter;
        this.executor = executor;
        this.onClose = onClose;
    }

    /**
     * 이벤트를 대기열에 넣는다. 보내기를 기다리지 않는다. 대기열이 가득 차면 연결을 닫고 끊는다.
     *
     * @param event 보낼 이벤트
     */
    void enqueue(SseEventBuilder event) {
        if (closed.get()) {
            return;
        }
        if (!pending.offer(event)) {
            close();
            log.debug("대시보드 SSE 연결이 이벤트를 읽지 않아 끊었습니다");
            // 보내는 중인 작업이 막혀 있으면 끝내기도 그 작업을 기다리므로 넣는 쪽이 기다리지 않도록 따로 돌린다
            executor.execute(emitter::complete);
            return;
        }
        scheduleDrain();
    }

    /** 연결을 닫는다. 남은 이벤트는 버리고 더 넣어도 보내지 않는다. 여러 번 불러도 정리 작업은 한 번만 돈다. */
    void close() {
        if (closed.compareAndSet(false, true)) {
            pending.clear();
            onClose.run();
        }
    }

    private void scheduleDrain() {
        if (draining.compareAndSet(false, true)) {
            executor.execute(this::drain);
        }
    }

    // 한 연결의 이벤트는 한 번에 한 작업만 보내 순서를 지킨다. 작업을 끝내기 직전에 들어온 이벤트는 다시 맡아 보낸다
    private void drain() {
        do {
            SseEventBuilder event;
            while (!closed.get() && (event = pending.poll()) != null) {
                send(event);
            }
            draining.set(false);
        } while (!closed.get() && !pending.isEmpty() && draining.compareAndSet(false, true));
    }

    // 보내지 못한 연결은 이미 끊긴 것이다. 컨테이너가 오류 콜백으로 정리하지만, 그 전에 다음 이벤트를 보내지 않도록 바로 닫는다
    private void send(SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            close();
            log.debug("대시보드 SSE 연결에 보내지 못해 구독자에서 뺐습니다", e);
        }
    }
}
