package com.orbit.server.domain.cdn.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import com.orbit.server.domain.cdn.repository.CdnPurgeRepository;
import java.time.Instant;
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

    @Test
    @DisplayName("#269: 퍼지를 요청하면 경로와 기록 시각을 남긴다")
    void recordsPurge() {
        service.request(OLD_PATH);

        assertThat(cdnPurgeRepository.findAll()).singleElement().satisfies(purge -> {
            assertThat(purge.getPath()).isEqualTo(OLD_PATH);
            assertThat(purge.getRequestedAt()).isNotNull();
        });
    }

    @Test
    @DisplayName("#269: 위치를 주면 그 뒤에 기록한 경로와 마지막 위치를 준다")
    void returnsPathsAfterPosition() {
        Long seen = latestIdAfter(OLD_PATH);
        Long last = latestIdAfter(NEW_PATH);

        assertThat(service.getPurges(seen)).isEqualTo(new CdnPurges(last, List.of(NEW_PATH)));
    }

    @Test
    @DisplayName("#269: 같은 경로를 여러 번 퍼지해도 경로는 한 번만 준다")
    void returnsDistinctPaths() {
        service.request(OLD_PATH);
        service.request(NEW_PATH);
        Long last = latestIdAfter(OLD_PATH);

        assertThat(service.getPurges(0L)).isEqualTo(new CdnPurges(last, List.of(OLD_PATH, NEW_PATH)));
    }

    // 위치가 그대로여야 Edge 가 다음 요청에서 같은 위치부터 이어 받는다
    @Test
    @DisplayName("#269: 위치 뒤에 기록이 없으면 빈 목록과 받은 위치를 그대로 준다")
    void keepsPositionWhenNothingNew() {
        Long last = latestIdAfter(OLD_PATH);

        assertThat(service.getPurges(last)).isEqualTo(new CdnPurges(last, List.of()));
    }

    // 처음 뜬 Edge Pod 는 캐시가 비어 있어 지울 것이 없다
    @Test
    @DisplayName("#269: 위치 없이 부르면 경로는 비우고 최신 위치만 준다")
    void returnsLatestPositionWithoutPaths() {
        service.request(OLD_PATH);
        Long last = latestIdAfter(NEW_PATH);

        assertThat(service.getPurges(null)).isEqualTo(new CdnPurges(last, List.of()));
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

    private Long latestIdAfter(String path) {
        service.request(path);
        return cdnPurgeRepository.findAll().stream()
                .map(CdnPurge::getId)
                .max(Long::compareTo)
                .orElseThrow();
    }
}
