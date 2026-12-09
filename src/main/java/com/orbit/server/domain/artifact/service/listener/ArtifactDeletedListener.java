package com.orbit.server.domain.artifact.service.listener;

import com.orbit.server.domain.artifact.domain.event.ArtifactDeleted;
import com.orbit.server.domain.artifact.service.OriginStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 파일을 삭제하면 Origin 저장소의 파일도 지운다. (#239)
 *
 * <p>삭제가 커밋된 뒤 같은 요청 안에서 처리해, 관리자가 삭제 응답을 받을 때는 Origin 파일도 지워져 있게 한다. Origin 은 외부 시스템이라
 * 트랜잭션 안에서 부르지 않는다. 지우지 못하면 {@link OriginStorage#delete} 가 기록만 남기고, 그 파일은 같은 차종·버전의 재등록을 막으므로
 * 수동으로 지운다.
 */
@Component
@RequiredArgsConstructor
public class ArtifactDeletedListener {

    private final OriginStorage originStorage;

    /**
     * @param event 삭제한 파일
     */
    // 삭제가 롤백되면 남은 행이 가리키는 파일을 지우지 않도록 커밋 뒤에만 처리한다
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void deleteOriginFile(ArtifactDeleted event) {
        originStorage.delete(event.file());
    }
}
