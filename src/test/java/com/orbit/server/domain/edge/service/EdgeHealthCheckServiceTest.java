package com.orbit.server.domain.edge.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import com.orbit.server.domain.edge.domain.Coordinates;
import com.orbit.server.domain.edge.domain.Edge;
import com.orbit.server.domain.edge.domain.Edges;
import com.orbit.server.domain.edge.service.config.EdgeHealthCheckProperties;
import com.orbit.server.global.logging.LogKeyValueCaptor;
import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EdgeHealthCheckServiceTest {

    private static final int THRESHOLD = 3;
    private static final String SUMMARY_LOG = "Edge 헬스체크를 마쳤습니다";

    private static final Edge SEOUL =
            new Edge("edge-seoul", "서울", URI.create("http://cdn.test:30081"), new Coordinates(37.5665, 126.9780));
    private static final Edge BUSAN =
            new Edge("edge-busan", "부산", URI.create("http://cdn.test:30083"), new Coordinates(35.1796, 129.0756));

    private final EdgeCatalog catalog = () -> new Edges(List.of(SEOUL, BUSAN), "edge-seoul");
    private final Set<Edge> downEdges = new HashSet<>();
    private final EdgeHealthBoard board =
            new EdgeHealthBoard(catalog, new EdgeHealthCheckProperties(Duration.ofSeconds(10), THRESHOLD));
    private final EdgeHealthCheckService service =
            new EdgeHealthCheckService(catalog, edge -> !downEdges.contains(edge), board);

    @Test
    @DisplayName("모든 Edge 가 응답하면 모두 정상 Edge 로 남긴다")
    void keepsRespondingEdges() {
        checkTimes(THRESHOLD);

        assertThat(board.healthyEdges()).containsExactly(SEOUL, BUSAN);
    }

    @Test
    @DisplayName("기준 횟수만큼 연속으로 응답하지 않은 Edge 만 정상 Edge 에서 뺀다")
    void excludesOnlyFailingEdge() {
        downEdges.add(BUSAN);

        checkTimes(THRESHOLD - 1);
        assertThat(board.healthyEdges()).containsExactly(SEOUL, BUSAN);

        checkTimes(1);
        assertThat(board.healthyEdges()).containsExactly(SEOUL);
    }

    @Test
    @DisplayName("빠진 Edge 가 다시 응답하면 다음 확인에서 되돌린다")
    void restoresRecoveredEdge() {
        downEdges.add(BUSAN);
        checkTimes(THRESHOLD);

        downEdges.remove(BUSAN);
        checkTimes(1);

        assertThat(board.healthyEdges()).containsExactly(SEOUL, BUSAN);
    }

    @Test
    @DisplayName("#255: 확인을 마칠 때마다 정상 Edge 수와 비정상 Edge ID 를 DEBUG 로 요약한다")
    void logsSummaryAtDebug() {
        downEdges.add(BUSAN);
        checkTimes(THRESHOLD - 1);

        try (LogKeyValueCaptor logs = LogKeyValueCaptor.of(EdgeHealthCheckService.class)) {
            checkTimes(1);

            assertThat(logs.levelOf(SUMMARY_LOG)).isEqualTo(Level.DEBUG);
            assertThat(logs.formattedMessageOf(SUMMARY_LOG)).endsWith("정상=1/2, 비정상=[edge-busan]");
        }
    }

    private void checkTimes(int times) {
        for (int i = 0; i < times; i++) {
            service.checkAll();
        }
    }
}
