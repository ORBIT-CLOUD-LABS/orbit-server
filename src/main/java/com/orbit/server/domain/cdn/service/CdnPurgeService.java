package com.orbit.server.domain.cdn.service;

import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.repository.CdnPurgeRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private final CdnPurgeRepository cdnPurgeRepository;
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
}
