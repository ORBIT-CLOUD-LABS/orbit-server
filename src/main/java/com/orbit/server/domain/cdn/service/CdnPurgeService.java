package com.orbit.server.domain.cdn.service;

import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.dto.projection.CdnPurgeEntry;
import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import com.orbit.server.domain.cdn.repository.CdnPurgeRepository;
import com.orbit.server.domain.cdn.service.config.CdnPurgeProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CDN Edge 캐시에서 지울 경로를 기록한다. 각 Edge Pod 가 5초마다 받아 가 자기 캐시에서 지운다. (#269)
 *
 * <p>Origin 경로는 차종·버전으로 정해져, 파일을 삭제한 뒤 같은 차종·버전을 다시 등록하면 같은 경로를 쓴다. Edge 는 경로로 캐시하므로 퍼지하지
 * 않으면 캐시에 남은 옛 파일을 내려주고 차량은 해시 검증에 실패한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CdnPurgeService {

    private static final long NO_PURGE_ID = 0L;
    // 오래 연결이 끊겼던 Edge 가 밀린 기록을 한 번에 받지 않도록 나눠 준다. 남은 기록은 다음 주기(5초)에 이어 받는다
    private static final int MAX_ENTRIES = 1_000;
    // 퍼지 기록을 넣은 뒤 삭제가 커밋되기까지 걸릴 수 있는 시간. Pod 끼리 시계가 어긋나는 정도보다도 충분히 길게 둔다
    static final Duration SETTLE_TIME = Duration.ofSeconds(30);

    private final CdnPurgeRepository cdnPurgeRepository;
    private final CdnPurgeProperties properties;
    private final Clock clock;

    /**
     * Edge 캐시에서 경로를 지우도록 기록한다.
     *
     * @param path 캐시에서 지울 Origin 경로
     */
    @Transactional
    public void request(String path) {
        CdnPurge purge = cdnPurgeRepository.save(new CdnPurge(path, clock.instant()));
        log.info("CDN 퍼지를 기록했습니다: purgeId={}, path={}", purge.getId(), path);
    }

    /** 보관 기간이 지난 퍼지 기록을 지운다. 그 뒤로는 연결이 끊겼던 Edge Pod 도 받아 가지 않는다고 본다. */
    @Transactional
    public void deleteExpired() {
        int deleted = cdnPurgeRepository.deleteRequestedBefore(clock.instant().minus(properties.retention()));
        if (deleted > 0) {
            log.info("보관 기간이 지난 CDN 퍼지 기록을 지웠습니다: {}건", deleted);
        }
    }

    /**
     * Edge 가 받아 갈 퍼지 목록을 만든다.
     *
     * <p>위치({@code after}) 없이 부르면 경로는 비우고 최신 위치만 준다. 처음 뜬 Edge Pod 는 캐시가 비어 있어 지울 것이 없고, 그 뒤의 기록만
     * 받으면 된다.
     *
     * <p>기록한 지 {@link #SETTLE_TIME} 이 지나지 않은 기록은 경로로는 주되 위치를 그 앞에서 멈춰, 다음 요청에서 다시 준다.
     *
     * @param after Edge 가 마지막으로 받은 위치. 처음이면 null
     * @return 위치 뒤의 경로와 이번 목록까지 받은 위치
     */
    // ID 는 INSERT 때 정해지고 커밋 순서와 다를 수 있다. 큰 ID 가 먼저 커밋됐을 때 위치를 그 뒤로 옮기면, 늦게 커밋된 작은 ID 를 Edge 가
    // 영영 받지 못한다. 기록은 삭제 커밋 직전에 넣으므로 일정 시간이 지난 기록 앞에는 아직 커밋되지 않은 기록이 없다고 본다.
    // 최근 기록을 몇 번 다시 주게 되지만, Edge 는 없는 캐시 파일을 넘어가므로 결과는 같다. 그 사이 Origin 삭제 전에 다시 캐시된 파일도 지운다
    @Transactional(readOnly = true)
    public CdnPurges getPurges(Long after) {
        Instant settledBefore = clock.instant().minus(SETTLE_TIME);
        if (after == null) {
            return new CdnPurges(
                    cdnPurgeRepository
                            .findLatestIdRequestedBefore(settledBefore)
                            .orElse(NO_PURGE_ID),
                    List.of());
        }
        List<CdnPurgeEntry> entries = cdnPurgeRepository.findAfter(after, Limit.of(MAX_ENTRIES));
        List<String> paths =
                entries.stream().map(CdnPurgeEntry::path).distinct().toList();
        long lastId = entries.stream()
                .filter(entry -> entry.requestedAt().isBefore(settledBefore))
                .mapToLong(CdnPurgeEntry::id)
                .max()
                .orElse(after);
        // Edge Pod 수에 비례해 5초마다 불리므로 DEBUG 로만 남긴다
        log.debug("CDN 퍼지 목록을 만들었습니다: after={}, lastId={}, 경로={}건", after, lastId, paths.size());
        return new CdnPurges(lastId, paths);
    }
}
