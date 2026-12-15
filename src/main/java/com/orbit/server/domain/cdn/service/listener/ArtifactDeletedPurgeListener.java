package com.orbit.server.domain.cdn.service.listener;

import com.orbit.server.domain.artifact.domain.event.ArtifactDeleted;
import com.orbit.server.domain.cdn.service.CdnPurgeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 파일을 삭제하면 그 경로를 Edge 캐시에서 지우도록 기록한다. (#269)
 *
 * <p>삭제한 경로는 차단 목록에서도 빠져, 같은 경로로 다시 등록하거나 만료 전의 옛 서명 URL 로 받으면 Edge 캐시에 남은 옛 파일이 내려간다.
 */
@Component
@RequiredArgsConstructor
public class ArtifactDeletedPurgeListener {

    private final CdnPurgeService cdnPurgeService;

    /**
     * @param event 삭제한 파일
     */
    // 삭제와 같은 트랜잭션에서 기록해, 삭제가 커밋되면 퍼지 기록도 반드시 남고 롤백되면 함께 사라지게 한다.
    // 기록하지 못하면 삭제도 실패시킨다. 퍼지 없이 삭제만 되면 다시 등록한 파일 대신 옛 캐시가 내려가기 때문이다
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void requestPurge(ArtifactDeleted event) {
        cdnPurgeService.request(event.file().path());
    }
}
