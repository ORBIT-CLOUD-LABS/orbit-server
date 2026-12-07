package com.orbit.server.domain.campaign.repository;

import com.orbit.server.domain.campaign.domain.Campaign;
import com.orbit.server.domain.campaign.dto.condition.CampaignFilter;
import com.orbit.server.domain.campaign.dto.projection.CampaignSummary;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 등록한 캠페인 저장소.
 *
 * <p>{@link #findById} 와 {@link #existsById} 는 활성 여부를 보지 않는다. 비활성 캠페인도 결과 기록과 상세 조회에는 필요하기 때문이다.
 */
public interface CampaignRepository extends JpaRepository<Campaign, Long> {

    /**
     * 이 차종을 대상으로 하는 활성 캠페인을 조회한다. 체크인 대상 판정에서 후보를 좁힐 때 쓴다. 일시 중지한 캠페인은 빠진다.
     *
     * <p>차종 외의 대상 조건은 여러 테이블에 걸치거나 문자열 비교가 틀리므로 DB 에서 거르지 않고, 차종으로만 좁힌 뒤 도메인에서 판정한다.
     *
     * @param model 대상 차종
     * @return 이 차종의 활성 캠페인. 없으면 빈 목록
     */
    // idx_campaign_status_model 인덱스를 타도록 상태와 차종으로만 거른다.
    // 대상 컬렉션을 함께 조인하면 캠페인마다 컬렉션 크기의 곱만큼 행이 불어나므로 fetch join 하지 않고
    // CampaignTarget 의 @BatchSize 로 읽는다 (#155)
    @Query("""
            select c from Campaign c
            where c.status = com.orbit.server.domain.campaign.domain.CampaignStatus.ACTIVE
              and c.condition.target.model = :model
            """)
    List<Campaign> findAllActiveByModel(@Param("model") String model);

    /**
     * 이 차종을 대상으로 하는 진행 중(활성·일시 중지) 캠페인을 조회한다. 등록할 때 중복 판정에서 후보를 좁힐 때 쓴다.
     *
     * <p>일시 중지한 캠페인은 재개하면 다시 활성이 되므로, 같은 캠페인을 새로 등록해 재개 뒤 중복이 생기지 않도록 함께 본다.
     * 차종으로만 좁히는 이유와 대상 컬렉션을 읽는 방식은 {@link #findAllActiveByModel} 과 같다.
     *
     * @param model 대상 차종
     * @return 이 차종의 활성·일시 중지 캠페인. 없으면 빈 목록
     */
    @Query("""
            select c from Campaign c
            where c.status in (
                    com.orbit.server.domain.campaign.domain.CampaignStatus.ACTIVE,
                    com.orbit.server.domain.campaign.domain.CampaignStatus.PAUSED)
              and c.condition.target.model = :model
            """)
    List<Campaign> findAllInProgressByModel(@Param("model") String model);

    /**
     * 카나리 정책이 있는 활성 캠페인을 조회한다. 자동 판정(#193)의 후보다. 적용 기간과 자동 판정 기준이 있는지는 도메인이 판정한다.
     *
     * @return 카나리 정책이 있는 활성 캠페인. ID 순서. 없으면 빈 목록
     */
    // 정책이 있으면 단계 시작 시각이 항상 있다 (CampaignRollout.isEmpty).
    // 캠페인은 관리자가 직접 등록하는 만큼만 쌓여 활성 카나리 캠페인은 몇 개라 엔티티로 읽는다
    @Query("""
            select c from Campaign c
            where c.status = com.orbit.server.domain.campaign.domain.CampaignStatus.ACTIVE
              and c.rollout.stageStartedAt is not null
            order by c.id
            """)
    List<Campaign> findAllActiveWithRollout();

    /**
     * 활성 캠페인이 배포하는 파일의 ID 를 조회한다. CDN Edge 다운로드 차단 목록(#209)이 차단하지 않을 파일을 고르는 데 쓴다. 일시
     * 중지·비활성 캠페인만 쓰는 파일은 빠진다.
     *
     * @return 활성 캠페인이 하나라도 쓰는 Artifact ID. 중복 없이, 순서는 정하지 않는다. 없으면 빈 목록
     */
    @Query("""
            select distinct c.artifactId from Campaign c
            where c.status = com.orbit.server.domain.campaign.domain.CampaignStatus.ACTIVE
            """)
    List<Long> findActiveArtifactIds();

    /**
     * 캠페인이 마지막으로 등록되거나 바뀐 시각을 조회한다. CDN Edge 다운로드 차단 목록(#209)의 version 을 만드는 데 쓴다.
     *
     * <p>바뀐 시각은 마지막 변경(CampaignChange)이다. 상태 변경뿐 아니라 카나리 승격도 남기므로 목록이 그대로여도 오를 수 있다.
     *
     * @return 가장 늦은 등록·변경 시각. 캠페인이 없으면 빈 값
     */
    // 등록 시각은 DB 시계, 변경 시각은 앱 시계라 변경 시각이 등록 시각보다 이를 수 있다. 캠페인마다 변경 시각으로 등록 시각을
    // 대신하면 그때 값이 내려가므로, 두 시각의 최댓값을 따로 구해 큰 쪽을 쓴다. 변경이 없으면 max 가 NULL 이라 등록 시각으로 채운다
    @Query("""
            select greatest(max(c.createdAt), coalesce(max(c.lastChange.changedAt), max(c.createdAt)))
            from Campaign c
            """)
    Optional<Instant> findLatestChangedAt();

    /**
     * 캠페인을 조회하며 트랜잭션이 끝날 때까지 잠근다. 상태 변경이 동시에 들어와도 순서대로 처리해, 먼저 비활성으로 끝낸 캠페인을 뒤늦은
     * 재개 요청이 되살리지 않게 한다.
     *
     * <p>트랜잭션 안에서 호출해야 한다. 트랜잭션 밖에서는 조회가 끝나는 즉시 잠금이 풀린다.
     *
     * @param id 캠페인 ID
     * @return 잠근 캠페인. 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Campaign c where c.id = :id")
    Optional<Campaign> lockById(@Param("id") Long id);

    /**
     * 이 파일을 배포하는 진행 중(활성·일시 중지) 캠페인을 조회한다. 파일을 폐기하면 이 캠페인들을 끝낸다. (#220)
     *
     * <p>일시 중지한 캠페인도 재개하면 다시 배포하므로 함께 끝낸다.
     *
     * @param artifactId Artifact ID
     * @return 진행 중 캠페인 ID. ID 순서. 없으면 빈 목록
     */
    // idx_campaign_artifact_id 인덱스로 파일의 캠페인만 읽는다
    @Query("""
            select c.id from Campaign c
            where c.artifactId = :artifactId
              and c.status in (
                    com.orbit.server.domain.campaign.domain.CampaignStatus.ACTIVE,
                    com.orbit.server.domain.campaign.domain.CampaignStatus.PAUSED)
            order by c.id
            """)
    List<Long> findInProgressIdsByArtifactId(@Param("artifactId") Long artifactId);

    /**
     * 캠페인 하나를 대상 컬렉션까지 함께 조회한다. 매니페스트 발급과 진행 현황처럼 읽자마자 대상 조건으로 판정하는 곳에서 쓴다.
     *
     * <p>{@link #findById} 처럼 활성 여부는 보지 않는다.
     *
     * @param id 캠페인 ID
     * @return 캠페인. 없으면 빈 값
     */
    // 캠페인 하나라 대상 컬렉션을 함께 조인해도 행은 그 캠페인의 컬렉션 크기의 곱에 그치므로 한 번에 읽는다.
    // 컬렉션이 모두 Set 이라 여러 개를 함께 fetch 해도 MultipleBagFetchException 이 나지 않는다
    @EntityGraph(
            attributePaths = {"condition.target.hwVersions", "condition.target.regions", "condition.target.factories"})
    Optional<Campaign> findWithTargetById(Long id);

    /**
     * 관리자가 보는 캠페인 목록을 조회한다. 목록은 필요한 컬럼만 읽도록 엔티티 대신 JPQL 생성자 표현식으로 바로
     * {@link CampaignSummary} 를 만든다.
     *
     * <p>캠페인은 관리자가 직접 등록하는 만큼만 쌓이므로 페이지 없이 전체를 돌려준다. 같은 밀리초에 등록된 캠페인도 순서가 정해지도록
     * ID 를 두 번째 정렬 기준으로 쓴다.
     *
     * @param filter 상태·차종 필터
     * @return 필터에 맞는 캠페인. 최근 등록한 순서. 없으면 빈 목록
     */
    // 필터 조합마다 메서드를 나누지 않도록 값이 없는 조건은 is null 로 건너뛴다
    @Query("""
            select new com.orbit.server.domain.campaign.dto.projection.CampaignSummary(
                c.id, c.artifactId, c.name.value, c.condition.target.model, c.status,
                c.condition.period.startAt, c.condition.period.endAt, c.createdAt)
            from Campaign c
            where (:#{#filter.status} is null or c.status = :#{#filter.status})
              and (:#{#filter.model} is null or c.condition.target.model = :#{#filter.model})
            order by c.createdAt desc, c.id desc
            """)
    List<CampaignSummary> findAllSummaries(@Param("filter") CampaignFilter filter);
}
