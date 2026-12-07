# JPA · 트랜잭션

Spring Data JPA(Hibernate) 를 쓰는 프로젝트의 규칙이다.

## 엔티티

- 도메인 모델과 JPA 엔티티는 같은 클래스로 쓴다. 매핑 전용 클래스를 따로 두지 않는다.
- JPA 용 기본 생성자는 `@NoArgsConstructor(access = AccessLevel.PROTECTED)` 로 만든다. 엔티티와 `@Embeddable` 클래스 모두 같다.
  JPA 만 쓰도록 `protected` 로 막고, 객체는 검증을 거치는 생성자로만 만든다.
- setter 를 두지 않는다. 상태는 의도를 드러내는 메서드로 바꾼다. (`changeStatus()` 가 아니라 `cancel()`)
- getter 는 응답 변환 같은 읽기에만 쓰고, 판단은 엔티티 메서드로 한다. 클래스에 Lombok `@Getter` 를 붙여 `getXxx()` 로 만든다. 엔티티와 `@Embeddable` 클래스 모두 같다.
  - 새 엔티티는 처음부터 클래스 단위 `@Getter` 를 붙인다. 아직 없는 기존 엔티티는 그 엔티티를 변경할 때 맞춘다.
  - 그대로 내보내면 안 되는 필드는 같은 이름의 getter 를 직접 만든다. Lombok 은 이미 있는 메서드를 만들지 않는다. 필드에 직접 만든 이유를 주석으로 남긴다.
    컬렉션은 수정할 수 없는 뷰를 돌려준다. (`CampaignTarget.getHwVersions()`)
    Hibernate 가 null 로 채울 수 있는 `@Embedded` 는 기본값으로 바꿔 돌려준다. (`CampaignCondition.getCurrentVersionRange()`)
  - 밖으로 내보낼 이유가 없는 민감한 필드(토큰 해시 등)는 `@Getter(AccessLevel.NONE)` 으로 막는다.
- 엔티티에 `@Setter`, `@Data`, `@ToString`, `@EqualsAndHashCode` 를 쓰지 않는다. 지연 로딩 필드를 건드리거나 순환 참조로 터진다.
- enum 컬럼은 `@Enumerated(EnumType.STRING)` 으로 저장한다. `ORDINAL` 은 상수 순서를 바꾸면 데이터가 틀어진다.
- 값 객체는 `@Embeddable` 로 매핑한다.

```java
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    private Member member;

    public void cancel() {
        if (status != OrderStatus.PAID) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_CANCELABLE);
        }
        status = OrderStatus.CANCELED;
    }
}
```

## 연관관계

- 모든 연관관계를 지연 로딩(`fetch = FetchType.LAZY`)으로 둔다. `@ManyToOne`, `@OneToOne` 은 기본값이 즉시 로딩이라 직접 적는다.
- 양방향 연관관계는 반대쪽에서 탐색할 이유가 있을 때만 만든다.
- `cascade`, `orphanRemoval` 은 같은 Aggregate 안의 부모·자식 사이에만 쓴다.

## N+1 과 조회

- 목록을 읽은 뒤 연관 엔티티를 쓰면 행마다 쿼리가 나간다(N+1). fetch join(`join fetch`)이나 `@EntityGraph` 로 함께 읽는다.
- 컬렉션을 fetch join 하면서 페이징하면 Hibernate 가 메모리에서 페이징한다. 컬렉션은 `default_batch_fetch_size` 로 묶어 읽는다.
- 목록·검색·통계처럼 일부 컬럼만 필요한 조회는 엔티티 대신 DTO(record) projection 으로 읽는다.
- 단건 상세는 엔티티를 읽어 트랜잭션 안에서 응답 DTO 로 바꾼다.
- 개발 환경에서는 실행 SQL 을 로그로 보며 N+1 을 확인한다. (`logging.level.org.hibernate.SQL: debug`)

```yaml
spring:
  jpa:
    open-in-view: false
    properties:
      hibernate:
        default_batch_fetch_size: 100
```

## Repository

- Aggregate 루트마다 하나 만든다. `JpaRepository<Xxx, ID>` 를 바로 상속하고 서비스가 주입받는다. 포트 인터페이스와 구현으로 나누지 않는다.
  - `JpaRepository` 의 삭제·일괄 저장 메서드도 노출되지만, 도메인 규칙상 지우지 않는 Aggregate 에서는 쓰지 않는다. 리뷰에서 확인한다.
  - `@Immutable` 뷰처럼 쓰기가 없는 대상은 쓰기 메서드가 없는 `Repository<Xxx, ID>` 를 상속한다. (`VehicleStatusViewRepository`)
- 값 객체를 컬럼 값으로 풀어야 하는 쿼리는 `default` 메서드로 감싸고, 서비스는 `default` 메서드를 쓴다. (`UpdateResultRepository.record`)
- 목록 조회의 projection 은 조회 결과 타입을 `dto/projection` 에 두고 `@Query` 의 JPQL 생성자 표현식으로 만든다. → [architecture.md](architecture.md) 의 의존 방향
- 메서드 이름 쿼리가 길어지면 `@Query` 로 쓴다.
- 없을 때의 처리는 서비스에서 기능 예외로 바꾼다. (`findById(id).orElseThrow(() -> new BusinessException(CampaignErrorCode.CAMPAIGN_NOT_FOUND))`)
  예외 클래스를 경우마다 만들지 않고 `ErrorCode` 로 구분한다. → [api.md](api.md) 의 오류 응답

## 트랜잭션

- `@Transactional` 은 service 에 둔다. 컨트롤러와 repository 에 두지 않는다.
- 조회만 하는 메서드는 `@Transactional(readOnly = true)` 로 둔다.
  - public 메서드가 모두 조회인 서비스는 클래스에 `@Transactional(readOnly = true)` 를 두고 메서드에는 다시 달지 않는다. 새 조회 메서드에 빠뜨리지 않게 하고, 클래스 선언만 봐도 조회 전용임을 알 수 있게 한다.
    조회 메서드 중 전파·격리 같은 설정이 다른 메서드만 메서드에 따로 둔다. (`ArtifactQueryService.lockAndGetAvailableById`)
  - 쓰기와 조회가 섞인 서비스는 메서드마다 둔다. 클래스에 `readOnly` 를 두면 쓰기 메서드에 `@Transactional` 을 빠뜨렸을 때 쓰기가 조용히 무시된다.
- 수정은 엔티티 메서드로 상태를 바꾸고 변경 감지에 맡긴다. 수정 뒤 `save()` 를 다시 부르지 않는다.
- 쓰기는 반드시 트랜잭션 안에서 한다. DB 왕복을 줄이려고 커넥션의 자동 커밋을 꺼 두었으므로(#225) 트랜잭션 밖의 쓰기는 오류 없이 반납 때 롤백된다.
  롤백에 기대지 않는 테스트는 데이터를 `@Sql(statements = "DELETE ...", executionPhase = AFTER_TEST_METHOD)` 로 지운다. `@Sql` 은 테스트 트랜잭션이 없으면 스스로 트랜잭션을 열고 커밋한다.
- `readOnly = true` 는 DB 에 전달하지 않는다(#225). 그래서 `readOnly` 트랜잭션 안의 `@Modifying` 쿼리를 DB 가 막지 않으므로, 쓰기를 넣지 않도록 리뷰에서 확인한다.
- 트랜잭션 안에서 외부 API 호출·메시지 발행을 하지 않는다. DB 커넥션을 오래 잡고, 롤백돼도 외부 호출은 되돌릴 수 없다.
  커밋 뒤에 할 일은 `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` 로 처리한다.
- 같은 클래스 안에서 `this.method()` 로 부르면 `@Transactional` 이 적용되지 않는다. (프록시를 거치지 않는다)
- checked 예외는 기본으로 롤백하지 않는다. 기능 예외는 unchecked 로 만든다.

## open-in-view

- `spring.jpa.open-in-view` 를 `false` 로 둔다. 기본값(`true`)은 응답을 다 쓸 때까지 DB 커넥션을 잡고, 컨트롤러에서 지연 로딩이 일어나 쿼리 위치를 알기 어렵게 만든다.

## 스키마

- 스키마 변경은 Flyway(또는 Liquibase) 마이그레이션 파일로 한다.
- `spring.jpa.hibernate.ddl-auto` 는 운영에서 `validate` 나 `none` 이다. `create`, `update` 를 쓰지 않는다.
- 이미 적용된 마이그레이션 파일은 고치지 않는다. 바꿀 내용은 새 파일로 추가한다.

### 배포 중 호환 (orbit)

OTA Main·Sub 클러스터는 같은 RDS 를 쓰고, 서버는 시작할 때 Flyway 로 스키마를 바꾼 뒤 `ddl-auto: validate` 로 엔티티와 맞는지 확인한다.
롤링 배포 중, Main·Sub 가 차례로 새 버전으로 바뀌는 동안, Git revert 로 이전 버전으로 되돌린 뒤에는 **직전 버전 코드가 새 스키마 위에서 돈다.**
그래서 마이그레이션은 아래 규칙을 지킨다.

1. 새 스키마에서 직전 버전 코드가 그대로 돌아야 한다.
   - 테이블·nullable 컬럼·인덱스·뷰 추가는 바로 한다.
   - 컬럼·테이블 삭제, 이름 변경, 타입 축소, NOT NULL·CHECK·UNIQUE 추가처럼 직전 코드가 읽거나 쓰다 실패하는 변경은 한 번에 하지 않는다 (2번 규칙).
   - 직전 코드의 엔티티가 매핑한 컬럼이 사라지면 `validate` 에서 서버가 뜨지 않는다. 남은 Pod 와 롤백한 Pod 가 모두 실패한다.
2. 호환되지 않는 변경은 두 번의 릴리스로 나눈다.
   - 첫 릴리스: 추가만 한다. 새 컬럼은 nullable 로 만들고, 코드는 새 컬럼을 쓰기 시작한다.
   - 다음 릴리스: 모든 클러스터가 첫 릴리스로 바뀐 뒤 제약을 걸거나 옛 컬럼을 지운다.
   - 예: `V5__add_artifact_signature.sql` 은 서명 컬럼을 nullable 로 추가했고, 등록 API 가 서명을 저장하게 된 뒤 `V9__make_artifact_signature_not_null.sql` 에서 NOT NULL 로 바꿨다.
   - 이름 변경은 "새 컬럼 추가 + 양쪽에 쓰기" → "새 컬럼만 읽기" → "옛 컬럼 삭제" 로 나눈다.
3. 제약을 거는 마이그레이션은 기존 데이터를 머지 전에 정리한다.
   - 머지된 마이그레이션은 그 PR 이든 다음 PR 이든 릴리스 때 함께 나간다. 제약을 어기는 행이 남아 있으면 마이그레이션이 실패하고 새 Pod 가 뜨지 않는다.
   - 정리 방법과 확인 쿼리를 마이그레이션 파일 주석에 적고 (예: `V9`), 운영 DB 정리가 끝난 것을 확인한 뒤 머지한다.
   - 마이그레이션 안에서 조용히 행을 지우거나 임의 값으로 채우지 않는다.
4. down 마이그레이션은 쓰지 않는다. 롤백은 코드(이미지)만 되돌린다.
   - 롤백한 이전 버전은 이미 적용된 새 스키마 위에서 돈다. 1·2번 규칙이 이것을 보장한다.
   - 잘못된 마이그레이션은 되돌리지 않고 다음 버전의 새 마이그레이션으로 고친다.

여러 Pod(Main·Sub 포함)가 동시에 시작해도 마이그레이션은 한 번만 적용된다.
Flyway 는 MySQL 에서 이름 있는 잠금(`GET_LOCK`)을 잡고 migrate 하므로, 다른 Pod 는 잠금이 풀릴 때까지 기다린 뒤 `flyway_schema_history` 를 보고 이미 적용된 버전을 건너뛴다.
마이그레이션이 오래 걸리면 기다리는 Pod 의 시작도 늦어지므로, 큰 테이블의 변경은 readiness·startup probe 시간 안에 끝나는지 먼저 확인한다.
