package com.orbit.server.domain.cdn.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.orbit.server.TestcontainersConfiguration;
import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.dto.projection.CdnPurgeEntry;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class CdnPurgeRepositoryTest {

    private static final Instant REQUESTED_AT = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired
    private CdnPurgeRepository cdnPurgeRepository;

    @Test
    @DisplayName("#269: 주어진 ID 뒤의 기록만 기록한 순서로 읽는다")
    void findsAfterIdInOrder() {
        CdnPurge first = save("/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT);
        CdnPurge second = save("/firmware/model-a/1.1.0/firmware.bin", REQUESTED_AT);
        CdnPurge third = save("/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT);

        assertThat(cdnPurgeRepository.findAfter(first.getId(), Limit.of(10)))
                .containsExactly(
                        new CdnPurgeEntry(second.getId(), "/firmware/model-a/1.1.0/firmware.bin", REQUESTED_AT),
                        new CdnPurgeEntry(third.getId(), "/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT));
    }

    @Test
    @DisplayName("#269: 최대 건수만큼 앞에서부터 읽는다")
    void findsUpToLimit() {
        CdnPurge first = save("/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT);
        save("/firmware/model-a/1.1.0/firmware.bin", REQUESTED_AT);

        assertThat(cdnPurgeRepository.findAfter(0L, Limit.of(1)))
                .containsExactly(
                        new CdnPurgeEntry(first.getId(), "/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT));
    }

    @Test
    @DisplayName("#269: 기준 시각보다 먼저 기록한 퍼지 가운데 가장 큰 ID 를 읽고, 없으면 비어 있다")
    void findsLatestIdRequestedBefore() {
        assertThat(cdnPurgeRepository.findLatestIdRequestedBefore(REQUESTED_AT)).isEmpty();

        CdnPurge before = save("/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT.minusMillis(1));
        save("/firmware/model-a/1.1.0/firmware.bin", REQUESTED_AT);

        assertThat(cdnPurgeRepository.findLatestIdRequestedBefore(REQUESTED_AT)).contains(before.getId());
    }

    @Test
    @DisplayName("#269: 기준 시각보다 먼저 기록한 퍼지만 지운다")
    void deletesRequestedBefore() {
        save("/firmware/model-a/1.0.0/firmware.bin", REQUESTED_AT.minusMillis(1));
        CdnPurge atThreshold = save("/firmware/model-a/1.1.0/firmware.bin", REQUESTED_AT);

        int deleted = cdnPurgeRepository.deleteRequestedBefore(REQUESTED_AT);

        assertThat(deleted).isEqualTo(1);
        assertThat(cdnPurgeRepository.findAll()).extracting(CdnPurge::getId).containsExactly(atThreshold.getId());
    }

    private CdnPurge save(String path, Instant requestedAt) {
        return cdnPurgeRepository.saveAndFlush(new CdnPurge(path, requestedAt));
    }
}
