package com.orbit.server.domain.cdn.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import com.orbit.server.domain.cdn.repository.CdnPurgeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CdnPurgeServiceTest {

    private static final String OLD_PATH = "/firmware/model-a/1.0.0/firmware.bin";
    private static final String NEW_PATH = "/firmware/model-a/1.1.0/firmware.bin";

    @Autowired
    private CdnPurgeService service;

    @Autowired
    private CdnPurgeRepository cdnPurgeRepository;

    @Autowired
    private Clock clock;

    @Test
    @DisplayName("#269: 위치를 주면 그 뒤에 기록한 경로와 마지막 위치를 준다")
    void returnsPathsAfterPosition() {
        Long seen = saveSettled(OLD_PATH);
        Long last = saveSettled(NEW_PATH);

        assertThat(service.getPurges(seen)).isEqualTo(new CdnPurges(last, List.of(NEW_PATH)));
    }

    @Test
    @DisplayName("#269: 같은 경로를 여러 번 퍼지해도 경로는 한 번만 준다")
    void returnsDistinctPaths() {
        saveSettled(OLD_PATH);
        saveSettled(NEW_PATH);
        Long last = saveSettled(OLD_PATH);

        assertThat(service.getPurges(0L)).isEqualTo(new CdnPurges(last, List.of(OLD_PATH, NEW_PATH)));
    }

    // 큰 ID 가 먼저 커밋됐을 때 위치를 그 뒤로 옮기면, 늦게 커밋되는 작은 ID 를 Edge 가 영영 받지 못한다
    @Test
    @DisplayName("#269: 막 기록한 퍼지는 경로로 주되 위치를 그 앞에서 멈춘다")
    void holdsPositionBeforeRecentPurges() {
        Long settled = saveSettled(OLD_PATH);
        service.request(NEW_PATH);

        assertThat(service.getPurges(0L)).isEqualTo(new CdnPurges(settled, List.of(OLD_PATH, NEW_PATH)));
        assertThat(service.getPurges(settled)).isEqualTo(new CdnPurges(settled, List.of(NEW_PATH)));
    }

    // 위치가 그대로여야 Edge 가 다음 요청에서 같은 위치부터 이어 받는다
    @Test
    @DisplayName("#269: 위치 뒤에 기록이 없으면 빈 목록과 받은 위치를 그대로 준다")
    void keepsPositionWhenNothingNew() {
        Long last = saveSettled(OLD_PATH);

        assertThat(service.getPurges(last)).isEqualTo(new CdnPurges(last, List.of()));
    }

    // 처음 뜬 Edge Pod 는 캐시가 비어 있어 지울 것이 없다. 막 기록한 퍼지는 아직 커밋되지 않은 앞 기록이 있을 수 있어 위치에 넣지 않는다
    @Test
    @DisplayName("#269: 위치 없이 부르면 경로는 비우고 막 기록한 퍼지 앞의 최신 위치만 준다")
    void returnsLatestSettledPositionWithoutPaths() {
        Long settled = saveSettled(OLD_PATH);
        service.request(NEW_PATH);

        assertThat(service.getPurges(null)).isEqualTo(new CdnPurges(settled, List.of()));
    }

    @Test
    @DisplayName("#269: 기록이 하나도 없으면 위치 없이 불러도 위치 0 을 준다")
    void returnsZeroWhenNoPurge() {
        assertThat(service.getPurges(null)).isEqualTo(new CdnPurges(0L, List.of()));
    }

    @Test
    @DisplayName("#269: 보관 기간이 지난 퍼지 기록만 지운다")
    void deletesExpiredPurges() {
        cdnPurgeRepository.save(new CdnPurge(OLD_PATH, Instant.parse("2000-01-01T00:00:00Z")));
        service.request(NEW_PATH);

        service.deleteExpired();

        assertThat(cdnPurgeRepository.findAll()).extracting(CdnPurge::getPath).containsExactly(NEW_PATH);
    }

    // 커밋이 끝났다고 보는 시간(CdnPurgeService.SETTLE_TIME)보다 충분히 전에 기록한 퍼지
    private Long saveSettled(String path) {
        Instant settled = clock.instant().minus(1, ChronoUnit.HOURS);
        return cdnPurgeRepository.save(new CdnPurge(path, settled)).getId();
    }
}
