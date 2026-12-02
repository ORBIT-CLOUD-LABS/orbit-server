# Spring 구조 · 설정

Spring Boot 4(Spring Framework 7) 기준이다. Java 코드 규칙과 검증 명령은 Java 프리셋 문서를 따른다.
이미 다른 구조를 쓰는 프로젝트는 기존 구조를 따르고, 새로 만드는 부분만 이 문서에 맞춘다.

## 패키지

기능(도메인) 단위로 먼저 나누고, 그 안을 레이어(`controller`, `dto`, `service`, `repository`, `domain`, `exception`)로 나누는 Spring 실무 관례를 따른다.
orbit 에서 기능 하나는 DDD 의 바운디드 컨텍스트다. → [../architecture.md](../architecture.md)

배치를 강제하는 규칙과 검사는 두지 않는다. 처음 보는 사람이 디렉터리 트리만 보고 특정 기능의 코드가 어디 있는지 짐작할 수 있는지를 기준으로 판단한다.

- 컨텍스트 이름은 [요구사항](../requirements.md)의 용어(유비쿼터스 언어)를 따른다.
- 레이어 사이에 주고받는 값은 `dto` 에 둔다. → 아래 [dto](#dto)
- 외부 시스템 연동 구현(포트의 구현)과 그 설정은 포트를 쓰는 컨텍스트의 `infra` 에 둔다. 포트는 `service` 에 둔다. (예: `artifact/infra/S3OriginStorage`)
- `global` 에는 특정 도메인을 모르는 기술 기반만 둔다. 여러 컨텍스트가 같은 의미와 규칙으로 쓰는 값 객체는 Shared Kernel(`domain/shared`)에 둔다.

### dto

`dto` 는 controller·service·repository 가 함께 쓰는 말단 패키지다. 역할별 하위 패키지로 나누고, 쓰는 것만 만든다.

| 하위 패키지 | 두는 것 | 예 |
| --- | --- | --- |
| `request` | API 요청 본문. 형식 검증(Bean Validation)을 둔다 | `RegisterVehicleRequest` |
| `response` | API 응답 본문 | `VehicleRegistrationResponse` |
| `command` | 서비스 입력 | `RegisterVehicleCommand` |
| `condition` | 목록·검색 조회의 검색 조건. 서비스가 받아 repository 에 그대로 넘긴다 | `CampaignFilter` |
| `result` | 서비스가 만들어 돌려주는 값 | `VehicleRegistrationResult` |
| `projection` | repository 가 만드는 조회 결과 | `VehicleProfile` |

- `result` 와 `projection` 은 누가 만드는지로 나눈다. repository 가 만들면 `projection`, service 가 만들면 `result` 다.
- 요청과 서비스 입력을 나누는 이유: 서비스는 값이 HTTP 의 어디(본문·경로·인증)에서 왔는지 모르게 한다. (`CheckInRequest.toCommand(vehicleId)`)
- 서비스 결과와 응답을 나누는 이유: 응답 형식이 바뀌어도 서비스와 다른 컨텍스트가 영향을 받지 않게 한다.

## 의존 방향

```text
controller ──▶ service ──▶ repository ──▶ domain
    │             │             │            ▲
    └─────────────┴─────────────┴──▶ dto ────┘
```

화살표는 의존할 수 있는 방향이다. 같은 방향이면 중간 레이어를 건너뛰어도 된다. (service → domain)

이 절의 규칙은 테스트로 검사하지 않는다. 리뷰에서 확인한다.

- `domain` 은 다른 레이어를 모른다. Spring 에 의존하지 않는다. (JPA 매핑 어노테이션만 예외)
  - 예외: Shared Kernel(`domain/shared`)의 값 객체는 쓸 수 있다.
- `dto` 는 `domain`·`exception` 과 다른 `dto` 만 안다. controller·service·repository 를 참조하지 않는다.
- controller 는 `request` 를 `command` 로 바꿔(`request.toCommand()`) 서비스에 넘기고, 서비스가 돌려준 `result`·`projection` 을 `response` 로 바꿔(`XxxResponse.from(result)`) 응답한다.
- service 는 `request` 를 받지 않는다. `response` 는 SSE 처럼 서비스가 직접 내보내는 응답을 만들 때만 쓴다.
- `global` 은 기능 패키지에 의존하지 않는다.
- 외부 시스템 연동은 서비스가 쓰는 포트(interface)를 두고 구현과 나눈다. 구현은 포트(interface·`record`)와 `domain`·`exception` 에만 의존한다. 유스케이스 서비스나 도메인 서비스를 직접 부르지 않는다.
- `exception` 은 어느 레이어에서든 쓸 수 있다.
- 목록·검색·대시보드처럼 필요한 컬럼만 읽는 조회는 Repository 의 `@Query` 에서 JPQL 생성자 표현식으로 `dto/projection` 의 record 를 바로 만든다. (예: `ArtifactRepository.findAllSummaries()`)
  - repository 는 `dto` 중 `projection`(조회 결과)과 `condition`(검색 조건)만 참조한다. repository 는 행을 record 로 돌려주고, 감싸거나 계산하는 일은 service 가 한다. 그렇게 만든 일급 컬렉션은 `result` 에 둔다. (`CampaignResultCounts` 는 `CampaignStatsService` 가 만든다)
  - `JpaRepository` 기본 메서드와 헷갈리지 않도록 메서드 이름에 결과 종류를 넣는다. (`findById` 가 아니라 `findSummaryById`)
- 다른 컨텍스트의 `domain`·`repository` 를 직접 참조하지 않는다. 그 컨텍스트의 서비스를 부를 때 주고받는 `command`·`result`·`projection` 은 쓸 수 있다. → [../architecture.md](../architecture.md) 의 컨텍스트 간 통신
- 기능 사이에 즉시 결과가 필요 없는 일은 도메인 이벤트(`ApplicationEventPublisher`, `@TransactionalEventListener`)로 나눈다.
- 기능끼리 순환하지 않는다. 순환이 생기면 아래 순서로 끊는다. 순환을 피하려고 기능을 한 패키지로 합치지 않는다.

### 순환을 끊는 순서

1. **의존 방향을 한쪽으로 정리한다.** 상위 개념이 하위 개념을 부르고 반대로는 부르지 않는다.
   예: `campaign` 은 `artifact` 를 부르고, `artifact` 는 `campaign` 을 모른다. 하위 컨텍스트에 필요한 값은 상위 컨텍스트가 인자로 넘긴다.
2. **두 컨텍스트가 함께 쓰는 개념을 별도 컨텍스트로 꺼낸다.** 두 컨텍스트가 그 컨텍스트만 바라보게 해서 서로를 모르게 한다.
   같은 의미와 규칙의 상태 없는 값 객체라면 `domain/shared` 에 둔다. → [../architecture.md](../architecture.md) 의 Shared Kernel
3. **즉시 결과가 필요 없는 일만 도메인 이벤트로 끊는다.** 결과를 돌려받으려고 이벤트를 주고받지 않는다.

어느 방법도 맞지 않으면 컨텍스트 경계가 잘못 나뉜 신호다. 혼자 정하지 않고 사람에게 묻는다.

## 레이어별 책임

| 레이어 | 둔다 | 두지 않는다 |
| --- | --- | --- |
| domain | 비즈니스 규칙, 상태 변경, 검증 | 트랜잭션, HTTP, 외부 API 호출 |
| service | 유스케이스 흐름 조율, 트랜잭션, 권한 확인 | 비즈니스 판단 (`if` 로 도메인 규칙 판단) |
| repository | DB 접근 | 비즈니스 규칙 |
| infra | 외부 시스템 연동 구현 | 비즈니스 규칙 |
| controller | 요청 검증(형식), DTO 변환, 응답 코드 | 비즈니스 로직 |
| dto | 레이어 사이에 주고받는 값, 다른 DTO·엔티티로부터의 변환 | 비즈니스 판단, 다른 레이어 참조 |

## 서비스가 커질 때

컨텍스트마다 서비스 하나(`OrderService`)로 시작하고, 커지면 유스케이스 단위로 나눈다.

- 나눌 신호: 생성자 의존이 5개를 넘는다. 또는 서로 다른 필드·의존만 쓰는 메서드 묶음이 한 클래스에 있다.
- 나누는 단위: 함께 바뀌는 유스케이스끼리 묶는다. 예: `OrderPlaceService`(주문·결제 요청), `OrderCancelService`(취소·환불), `OrderQueryService`(조회)
- 나눈 서비스가 서로를 부르기 시작하면 공통 로직을 도메인 객체나 `XxxPolicy` 로 내린다.
- 검사는 하지 않는다. 의존 수만으로는 나눌지 판단할 수 없어서 신호로만 쓴다.

## 빈과 주입

- 생성자로 주입한다. 필드 주입(`@Autowired` 필드)을 쓰지 않는다. 생성자가 하나면 `@Autowired` 를 붙이지 않는다.
- 주입받는 필드는 `private final` 이다. Lombok 을 쓰면 `@RequiredArgsConstructor` 로 생성자를 만든다.
- 구현이 하나뿐인 서비스에 인터페이스를 만들지 않는다. (`XxxServiceImpl` 금지)
- 현재 시각은 `Clock` 빈을 주입받아 쓴다. 테스트에서 시각을 고정할 수 있다.

## DTO 경계

- 컨트롤러는 엔티티를 요청으로 받거나 응답으로 돌려주지 않는다. 지연 로딩 예외, 순환 참조, 내부 필드 노출이 생긴다.
- 요청·응답 DTO 는 `record` 로 만든다.
- 엔티티·서비스 결과 → 응답 변환은 DTO 의 정적 팩토리(`OrderResponse.from(order)`)에 둔다. 엔티티가 DTO 를 모르게 한다.

```java
public record OrderResponse(Long id, String status, int totalPrice) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.getId(), order.getStatus().name(), order.totalPrice());
    }
}
```

## 설정

- 설정 값은 `@ConfigurationProperties` 와 `record` 로 묶어 받는다. `@Value` 를 여러 클래스에 흩어 두지 않는다.
- `@Validated` 와 Bean Validation 으로 애플리케이션 시작 시점에 검증한다. 값이 틀리면 뜨지 않는다.
- 비밀값은 설정 파일에 적지 않고 `${DB_PASSWORD}` 처럼 환경변수를 참조한다.
- 환경별 설정은 `application-<profile>.yml` 로 나누고, 운영 값은 환경변수로 덮어쓴다.

```java
@Validated
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(@NotBlank String baseUrl, @NotNull Duration timeout) {}
```

- 설정을 쓰는 컨텍스트의 `XxxConfig` 클래스에 `@EnableConfigurationProperties(XxxProperties.class)` 를 붙여 등록한다. (`CheckInConfig`)
  애플리케이션 클래스에 `@ConfigurationPropertiesScan` 을 붙이지 않는다. 등록 방식이 두 가지로 갈리기 때문이다.

## null

- Spring Boot 4 는 JSpecify 로 null 가능성을 표시한다. null 이 될 수 있는 반환값·파라미터에는 `org.jspecify.annotations.Nullable` 을 붙인다.
- Spring 의 `org.springframework.lang.Nullable` 은 새로 쓰지 않는다.
