package com.orbit.server.domain.edge.service;

import com.orbit.server.domain.edge.domain.Edge;
import com.orbit.server.domain.edge.dto.result.EdgeStatus;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 설정된 모든 Edge 의 상태를 한 번 확인해 결과를 기록한다. 주기 실행은 {@code scheduler.EdgeHealthCheckScheduler} 가 맡는다.
 *
 * <p>Edge Deployment 를 0 으로 줄이는 것처럼 운영 중에 Edge 를 빼는 일은 설정 변경 없이 이 확인이 처리한다.
 */
@Slf4j
@Service
public class EdgeHealthCheckService {

    private final EdgeCatalog catalog;
    private final EdgeHealthProbe probe;
    private final EdgeHealthBoard board;

    public EdgeHealthCheckService(EdgeCatalog catalog, EdgeHealthProbe probe, EdgeHealthBoard board) {
        this.catalog = catalog;
        this.probe = probe;
        this.board = board;
    }

    public void checkAll() {
        catalog.edges().all().forEach(this::check);
        logSummary();
    }

    private void check(Edge edge) {
        if (probe.isUp(edge)) {
            board.recordSuccess(edge);
            return;
        }
        board.recordFailure(edge);
    }

    // EdgeHealthBoard 는 판정이 바뀔 때만 남겨 지금 몇 개가 정상인지는 알 수 없으므로 주기마다 남긴다.
    // 운영에서 볼 정상↔비정상 전환은 EdgeHealthBoard 가 WARN·INFO 로 남기므로, 주기마다 쌓이는 이 요약은 DEBUG 로 둔다
    private void logSummary() {
        List<EdgeStatus> statuses = board.statuses();
        List<String> unhealthyIds = statuses.stream()
                .filter(status -> !status.healthy())
                .map(EdgeStatus::edgeId)
                .toList();
        log.debug(
                "Edge 헬스체크를 마쳤습니다: 정상={}/{}, 비정상={}",
                statuses.size() - unhealthyIds.size(),
                statuses.size(),
                unhealthyIds);
    }
}
