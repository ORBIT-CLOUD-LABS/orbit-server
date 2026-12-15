package com.orbit.server.domain.cdn.service;

import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.dto.projection.CdnPurgeEntry;
import com.orbit.server.domain.cdn.dto.result.CdnPurges;
import com.orbit.server.domain.cdn.repository.CdnPurgeRepository;
import com.orbit.server.domain.cdn.service.config.CdnPurgeProperties;
import java.time.Clock;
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
     * @param after Edge 가 마지막으로 받은 위치. 처음이면 null
     * @return 위치 뒤의 경로와 이번 목록까지 받은 위치
     */
    @Transactional(readOnly = true)
    public CdnPurges getPurges(Long after) {
        if (after == null) {
            return new CdnPurges(cdnPurgeRepository.findLatestId().orElse(NO_PURGE_ID), List.of());
        }
        List<CdnPurgeEntry> entries = cdnPurgeRepository.findAfter(after, Limit.of(MAX_ENTRIES));
        if (entries.isEmpty()) {
            return new CdnPurges(after, List.of());
        }
        List<String> paths =
                entries.stream().map(CdnPurgeEntry::path).distinct().toList();
        CdnPurges purges = new CdnPurges(entries.getLast().id(), paths);
        // Edge Pod 수에 비례해 5초마다 불리므로 DEBUG 로만 남긴다
        log.debug("CDN 퍼지 목록을 만들었습니다: after={}, lastId={}, 경로={}건", after, purges.lastId(), paths.size());
        return purges;
    }
}
