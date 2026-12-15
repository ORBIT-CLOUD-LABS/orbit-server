package com.orbit.server.domain.cdn.repository;

import com.orbit.server.domain.cdn.domain.CdnPurge;
import com.orbit.server.domain.cdn.dto.projection.CdnPurgeEntry;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CdnPurgeRepository extends JpaRepository<CdnPurge, Long> {

    /**
     * @param afterId 이 ID 보다 뒤의 기록만 읽는다
     * @param limit 읽을 최대 건수
     * @return 기록된 순서(ID 오름차순)의 퍼지 기록
     */
    // ID 순서로 읽어야 Edge 가 받은 마지막 ID 까지는 모두 받은 것이 되어, 다음 요청에서 빠짐없이 이어 받는다
    @Query("""
            select new com.orbit.server.domain.cdn.dto.projection.CdnPurgeEntry(p.id, p.path, p.requestedAt)
            from CdnPurge p
            where p.id > :afterId
            order by p.id
            """)
    List<CdnPurgeEntry> findAfter(@Param("afterId") long afterId, Limit limit);

    /**
     * @param threshold 이 시각보다 먼저 기록한 퍼지만 본다
     * @return 그 가운데 가장 큰 ID. 없으면 비어 있다
     */
    @Query("select max(p.id) from CdnPurge p where p.requestedAt < :threshold")
    Optional<Long> findLatestIdRequestedBefore(@Param("threshold") Instant threshold);

    /**
     * @param threshold 이 시각보다 먼저 기록한 퍼지를 지운다
     * @return 지운 건수
     */
    @Modifying
    @Query("delete from CdnPurge p where p.requestedAt < :threshold")
    int deleteRequestedBefore(@Param("threshold") Instant threshold);
}
