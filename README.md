<div align="center">

# orbit-server

ORBIT의 OTA Server입니다.<br>
펌웨어와 캠페인을 관리하고, 차량의 체크인을 받아 업데이트 대상 여부와 다운로드할 CDN Edge를 결정합니다.<br>
펌웨어 파일은 차량이 CDN Edge에서 직접 다운로드하며, 이 서버를 거치지 않습니다.

[구조](#구조) | [업데이트 흐름](#업데이트-흐름) | [주요 기능](#주요-기능) | [API](#api) | [로컬 실행](#로컬-실행) | [설정](#설정) | [테스트](#테스트) | [배포](#배포) | [문서](#문서)

</div>

## 구조

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.svg">
  <img src="docs/images/overview-light.svg" alt="차량, 캠페인 대시보드, CDN Edge가 각자의 인증 수단으로 OTA Server API를 호출하고, 서버는 MySQL에 상태를, S3에 펌웨어를 저장하는 구조" width="880">
</picture>

코드는 도메인별 패키지로 나누고, 각 패키지 안을 `controller`, `service`, `repository`, `domain`으로 구분합니다.
다른 도메인의 데이터는 그 도메인의 서비스나 이벤트로만 접근합니다.

```text
src/main/java/com/orbit/server
├── domain
│   ├── vehicle      차량 등록, 차량별 토큰 발급
│   ├── update       체크인, 매니페스트 발급, 업데이트 결과 기록
│   ├── campaign     캠페인, 카나리 단계, 대상 판정
│   ├── artifact     펌웨어 등록, 서명 검증, 폐기
│   ├── edge         Edge 헬스체크, 가까운 Edge 선택
│   ├── cdn          Edge 캐시 퍼지 기록
│   ├── monitoring   대시보드 조회, 실시간 전송, 카나리 자동 판정
│   └── shared       여러 도메인이 함께 사용하는 값 객체
└── global           인증, 예외 처리, 공통 응답, 로깅
```

기술: Java 21, Spring Boot 4.1, Spring Security, JPA, Flyway, MySQL 8.4, AWS SDK(S3), Caffeine

## 업데이트 흐름

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/sequence-dark.svg">
  <img src="docs/images/sequence-light.svg" alt="차량이 체크인하면 OTA Server가 Database를 조회해 업데이트 여부를 응답하고, 차량이 CDN Edge에서 펌웨어를 다운로드해 설치한 뒤 결과를 보고하는 시퀀스 다이어그램" width="880">
</picture>

업데이트 대상 차량은 다운로드 전에 매니페스트를 요청해 서명된 다운로드 URL을 받습니다. 결과는 다음 체크인에 포함해 보고합니다.

## 주요 기능

| 기능 | 동작 |
| --- | --- |
| 체크인 | 차량의 현재 버전, 위치, 업데이트 결과를 기록하고 대상 캠페인과 다음 체크인까지의 시간을 응답합니다. |
| 대상 판정 캐시 | 차종별 판정 규칙을 파드 메모리에 2초간 보관해 체크인의 DB 조회를 줄입니다. 갱신 중에도 체크인은 이전 값으로 판정합니다. |
| 매니페스트 발급 | 요청 시점에 대상 여부를 다시 확인하고, 파일 크기와 SHA-256, 서명된 다운로드 URL, 예비 Edge URL을 응답합니다. |
| Edge 선택 | 10초마다 Edge 상태를 확인해 연속 3회 실패한 Edge를 제외하고, 남은 Edge 중 차량과 가까운 순서로 선택합니다. |
| 카나리 배포 | 대상 차량을 단계별 누적 비율로 나눠 배포합니다. 실패율이 기준을 초과하면 캠페인을 일시 중지하고, 조건을 충족하면 다음 단계로 승격합니다. |
| 펌웨어 서명 검증 | 펌웨어 등록 시 Ed25519 서명을 검증하고, 통과한 파일만 S3에 저장합니다. |
| 다운로드 차단과 캐시 퍼지 | 활성 캠페인이 없는 펌웨어는 차단 목록으로, 삭제한 펌웨어는 퍼지 목록으로 CDN Edge에 제공합니다. |
| 실시간 현황 | 1초마다 변경된 차량 상태를 SSE로 전송합니다. 재연결 시 놓친 변경분부터 전송합니다. |

## API

모든 경로는 `/api/v1`로 시작합니다. 아래 표에 없는 경로는 거부합니다.

| 경로 | 호출 주체 | 인증 | 용도 |
| --- | --- | --- | --- |
| `/vehicles/register` | 차량 | 등록 키 | 차량 등록, 차량 토큰 발급 |
| `/vehicles/{vehicleId}/...` | 차량 | 차량 토큰 | 체크인, 매니페스트 |
| `/admin/...` | 대시보드 | 관리자 토큰 | 펌웨어, 캠페인, 차량 관리 |
| `/dashboard/...` | 대시보드 | 관리자 토큰 | 차량과 Edge 현황, SSE 스트림 |
| `/internal/cdn/...` | CDN Edge | `X-Cdn-Token` 헤더 | 차단 목록, 퍼지 목록 |

등록 키와 토큰은 `Authorization: Bearer` 헤더로 전달합니다. CDN Edge만 전용 헤더를 사용합니다.
요청과 응답 형식은 로컬 실행 후 Swagger UI에서 확인합니다.

## 로컬 실행

JDK 21과 Docker가 필요합니다.

1. MySQL을 실행합니다.

   ```bash
   docker run -d --name orbit-mysql -p 3306:3306 \
     -e MYSQL_ROOT_PASSWORD=local -e MYSQL_DATABASE=vehicle_db mysql:8.4
   ```

2. 환경 변수 파일을 생성합니다.

   ```bash
   cp .env.example .env
   ```

3. 펌웨어 서명에 사용할 로컬 키를 저장소 밖에 생성하고, 공개 키를 출력합니다.

   ```bash
   openssl genpkey -algorithm ed25519 -out ~/orbit-local-signing.pem
   openssl pkey -in ~/orbit-local-signing.pem -pubout -outform DER | tail -c 32 | base64
   ```

4. `.env`에서 다음 세 값을 입력합니다. 나머지는 `local` 프로필에 기본값이 있습니다.

   ```properties
   DB_USERNAME=root
   DB_PASSWORD=local
   orbit.signing.public-keys.v1=<3번에서 출력한 공개 키>
   ```

5. 서버를 실행합니다. 테이블은 Flyway가 생성합니다.

   ```bash
   ./gradlew bootRun --args='--spring.profiles.active=local'
   ```

`http://localhost:8080/actuator/health`의 응답이 `UP`이면 정상입니다. API 문서는 `http://localhost:8080/swagger-ui/index.html`에 있습니다.
펌웨어 업로드까지 확인하려면 S3 호환 저장소(SeaweedFS 등)를 `http://localhost:8333`에 실행합니다.

## 설정

운영 환경에서는 다음 값을 반드시 주입합니다. 전체 항목과 설명은 [.env.example](.env.example)과 [application.yml](src/main/resources/application.yml)에 있습니다.

| 환경 변수 | 내용 |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | MySQL 접속 정보 |
| `ORIGIN_REGION`, `ORIGIN_BUCKET`, `ORIGIN_ACCESS_KEY`, `ORIGIN_SECRET_KEY` | 펌웨어를 저장하는 S3 |
| `ENROLLMENT_KEY`, `ADMIN_TOKEN`, `CDN_EDGE_TOKEN` | 차량 등록 키, 관리자 토큰, Edge 토큰 |
| `ORBIT_SIGNING_PUBLICKEYS_V1` | 펌웨어 서명 공개 키. 이름 끝이 키 버전입니다. |
| `CDN_URL_SIGNING_KEY_ID`, `CDN_URL_SIGNING_SECRET` | 다운로드 URL 서명. CDN Edge와 같은 값을 사용합니다. |

CDN Edge 목록은 환경 변수가 아닌 별도 YAML 파일로 주입합니다. 형식은 [예시 파일](src/test/resources/cdn/application-cdn.yml)에 있습니다.

## 테스트

```bash
./gradlew spotlessApply
./gradlew build
```

DB 테스트는 Testcontainers가 MySQL 8.4를 실행하므로 Docker가 필요합니다.
필드 주입 금지, 트랜잭션 위치 같은 코드 규칙은 ArchUnit 테스트로 검사합니다.
PR에서는 같은 빌드와 형식 검사가 GitHub Actions에서 실행됩니다.

## 배포

1. 작업 브랜치를 `develop`에 머지합니다.
2. `develop`에서 `main`으로 PR을 생성하고 릴리스 라벨을 지정합니다.
3. 머지 시 GitHub Actions가 이미지를 GHCR에 push하고, [orbit-gitops](https://github.com/ORBIT-CLOUD-LABS/orbit-gitops)에 배포 PR을 생성합니다.
4. 배포 PR이 검사를 통과하면 자동으로 머지되고, Argo CD가 OTA Main과 Sub 클러스터에 반영합니다.

버전 규칙과 되돌리는 방법은 [docs/release.md](docs/release.md)에 있습니다.

## 문서

| 문서 | 내용 |
| --- | --- |
| [docs/architecture.md](docs/architecture.md) | 도메인 설계 규칙 |
| [docs/spring-java/](docs/spring-java) | 패키지 구조, JPA, API, 테스트 규칙 |
| [docs/java/](docs/java) | 코드 작성, 로깅, 린트와 CI 규칙 |
| [docs/caching.md](docs/caching.md) | 대상 판정 캐시의 동작과 보관 시간 |
| [docs/release.md](docs/release.md) | 이미지 발행과 릴리스 |

전체 시스템은 [ORBIT 소개](https://github.com/ORBIT-CLOUD-LABS)에서 확인할 수 있습니다.
