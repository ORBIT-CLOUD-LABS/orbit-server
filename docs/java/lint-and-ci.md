# 린트 · CI

## 린트 (Spotless + palantir-java-format)

orbit 은 `build.gradle`(Groovy DSL)에 아래처럼 설정되어 있다. 버전을 올릴 때는 이 문서도 함께 고친다.

palantir-java-format 은 Google Java Style 을 바탕으로 들여쓰기 4칸, 줄 길이 120 을 쓴다.

```groovy
plugins {
	id 'java'
	id 'com.diffplug.spotless' version '8.10.3'
}

java {
	toolchain {
		// 로컬에 설치된 JDK 와 상관없이 같은 버전으로 컴파일·테스트한다.
		languageVersion = JavaLanguageVersion.of(21)
	}
}

spotless {
	java {
		palantirJavaFormat('2.102.0')
		removeUnusedImports()
	}
}
```

| 명령 | 용도 |
| --- | --- |
| `./gradlew spotlessApply` | 포맷 적용 |
| `./gradlew spotlessCheck` | 포맷 검사 (작업 마무리, CI) |

작업을 마치기 전에 `./gradlew spotlessApply` 로 포맷을 맞추고 아래 검증 명령을 실행한다.

- Spotless 플러그인을 적용하면 `spotlessCheck` 이 `check` 에 연결되어, 포맷이 틀리면 `./gradlew build` 도 실패한다.
- JDK 버전은 위 toolchain 으로 고정한다. 버전을 바꾸면 toolchain 과 CI 의 JDK 를 함께 고친다.

## IntelliJ

IDE 포맷터는 편의용이다. 최종 판정은 `spotlessCheck` 이다.

1. Settings > Plugins > Marketplace 에서 `palantir-java-format` 을 설치하고 IDE 를 재시작한다.
2. Settings > Other Settings > palantir-java-format Settings 에서 Enable 을 체크한다. (프로젝트마다 한 번씩 켠다)
3. Settings > Build, Execution, Deployment > Build Tools > Gradle 의 Gradle JVM 을 toolchain 과 같은 버전으로 맞춘다.

## CI

orbit CI(`.github/workflows/ci.yml`)는 아래 명령을 실행한다. `spotlessCheck` 이 `check` 에 연결되어 있어 `build` 에서 함께 돈다.

```bash
./gradlew build
```

- CI 의 JDK 는 toolchain 과 같은 21 을 쓴다.
- `gradlew` 가 없는 저장소(지침만 있는 저장소)에서는 건너뛴다.
- 버전을 올릴 때는 이 문서의 스니펫과 CI 설정을 같이 고친다.

### PR 필수 검사

모든 PR에서 아래 검사 4개가 돈다. 대상 브랜치·`paths` 필터를 두지 않는다. 필수 검사가 건너뛰어져 결과가 생기지 않으면 GitHub가 PR을 "검사 대기"로 두어 머지할 수 없기 때문이다.

| 검사 이름 | 워크플로 | 내용 |
| --- | --- | --- |
| `build` | `CI` (`ci.yml`) | `./gradlew build`. Testcontainers MySQL에 Flyway 마이그레이션까지 적용한 테스트를 포함한다 |
| `docker-build` | `CI` (`ci.yml`) | `Dockerfile`, `.dockerignore`, `build.gradle`, `settings.gradle`, `gradle/` 중 하나가 바뀐 PR만 이미지를 빌드해 본다. push 하지 않는다. 나머지 PR은 잡 안에서 건너뛰고 통과한다 |
| `release-label` | `Release label` (`release-label.yml`) | `release:patch`·`release:minor`·`release:major` 중 0개 또는 1개. 2개 이상이거나 main이 아닌 PR에 붙으면 실패한다. 라벨을 붙이거나 떼면 다시 검사한다 |
| `main-source` | `Main source` (`main-source.yml`) | main 대상 PR이면 이 저장소의 `develop`에서 온 것인지 본다. 아니면 실패한다. main이 아닌 PR은 통과한다 |

브랜치는 `task/*` → `develop` → `main` 한 방향으로만 올라간다. ruleset에는 출발 브랜치를 제한하는 설정이 없어 `main-source` 검사로 막는다.

`CI`는 `develop`, `main`, `phase1` push 에서도 돈다. `main` 은 배포 브랜치라 `develop` → `main` 머지 커밋도 한 번 더 검사한다. push 에서 `docker-build` 는 건너뛴다.

### 릴리스 라벨

릴리스 라벨은 `develop` → `main` PR에 붙여 머지 뒤 배포할 버전을 정한다. 라벨이 없으면 검사만 하고 배포하지 않는다. 다른 PR에는 붙이지 않는다.

| 라벨 | 붙이는 변경 |
| --- | --- |
| `release:patch` | 버그 수정 |
| `release:minor` | 기존 기기·클라이언트와 호환되는 기능 추가 |
| `release:major` | 기존 기기·클라이언트를 깨는 변경 (API·프로토콜 호환이 깨짐) |

### CI 결과 코멘트

- `CI result comment` 는 PR CI 완료 이벤트만 받아, 현재 head SHA 가 일치하는 열린 PR 에 결과를 게시한다. 대상 브랜치는 가리지 않는다.
- 성공·실패 등의 결과, 검사한 PR head SHA, 해당 실행 시도 링크를 표시한다. CI 의 checkout 은 기본 설정대로 PR merge ref 를 사용한다.
- `orbit:ci-result` 마커가 있는 `github-actions[bot]` 코멘트 하나를 갱신한다. 오래된 SHA·실행·시도의 결과와 중복 이벤트는 무시한다.
- 게시 작업은 `actions: read`, `pull-requests: write` 만 사용한다. PR 코드·아티팩트·캐시를 실행하거나 읽지 않는다.
- `workflow_run` 은 워크플로 파일이 기본 브랜치(`develop`)에 있어야 동작한다. 반영 전 PR 에서는 코멘트가 생기지 않는다.

### Ruleset 설정 (GitHub 화면, 관리자)

워크플로만으로는 머지를 막지 않는다. 기본 브랜치 ruleset 에서 설정한다.

Settings → Rules → Rulesets

1. `develop` ruleset: 기존 규칙(승인, 대화 해결, 머지 방식)은 그대로 두고, Require status checks to pass 켜기 → `build`, `docker-build`, `release-label` 추가.
2. `main` ruleset (없으면 대상 브랜치 `main`으로 새로 만든다):
   - Restrict deletions, Block force pushes
   - Require a pull request before merging, Allowed merge methods는 **Merge** 만 (Squash·Rebase는 `develop`과 이력이 갈라진다)
   - Require status checks to pass → `build`, `docker-build`, `release-label`, `main-source` 추가
   검사 이름은 위 표와 같아야 하고, PR 에서 한 번 돌아야 목록에 나온다.
3. Settings → Labels 에 `release:patch`, `release:minor`, `release:major` 를 만든다.

### 설정 뒤 확인

1. 문서만 바꾼 PR 에서 검사 4개가 모두 생기고 통과하는지(`docker-build` 는 건너뜀 메시지) 확인한다.
2. `build.gradle` 을 바꾼 PR 에서 `docker-build` 가 실제로 이미지를 빌드하는지 확인한다.
3. 릴리스 라벨 2개를 붙인 PR 에서 `release-label` 이 실패하고, 하나를 떼면 다시 통과하는지 확인한다.
4. 검사가 대기 중이거나 실패한 PR 의 머지 버튼이 막히는지 확인한다.
   - `task/*` → `main` PR 에서 `main-source` 가 실패하고, `develop` → `main` PR 에서는 통과하는지 확인한다.
   - `develop` 대상 PR 에 릴리스 라벨을 붙이면 `release-label` 이 실패하는지 확인한다.
5. CI 결과 코멘트: 실패하는 커밋을 push 하면 같은 코멘트가 새 SHA·실패로 바뀌고, 재실행해도 코멘트가 늘지 않는지 확인한다.

## 코드 규칙 테스트

`src/test/java/CodingRulesTest.java` 는 바이트코드로 판단할 수 있는 코드 작성 규칙을 ArchUnit 으로 검사한다. `./gradlew build` 에 테스트로 포함된다.
ArchUnit 의존성(`com.tngtech.archunit:archunit-junit5`)은 `build.gradle` 의 `testImplementation` 으로 둔다. 컴파일된 main 클래스만 읽는다.

| 규칙 | 근거 문서 |
| --- | --- |
| `System.out`·`System.err`·`printStackTrace` 를 쓰지 않는다 | [logging-and-security.md](logging-and-security.md) |
| `java.util.logging` 타입의 필드를 쓰지 않는다 | [logging-and-security.md](logging-and-security.md) |
| `Exception`·`RuntimeException`·`Throwable` 을 그대로 던지지 않는다 | [clean-code.md](clean-code.md) |
| `java.time` 의 인자 없는 `now()` 를 부르지 않는다 (`now(Clock)` 은 허용) | [testing.md](testing.md) |
| `Optional` 을 필드 타입과 파라미터 타입으로 쓰지 않는다 (반환 타입은 허용) | [clean-code.md](clean-code.md) |
| `ObjectInputStream` 에 의존하지 않는다 | [logging-and-security.md](logging-and-security.md) |

판단이 필요한 규칙(이름, 한 가지 일만 하는가, 로그 문구 등)은 검사하지 않고 문서와 리뷰에 맡긴다.

### 기준선

모든 규칙은 `FreezingArchRule` 로 감싸 있다. 이미 있는 위반은 기준선(`src/test/resources/archunit_store`)에 기록해 두고 **새 위반만** 실패시킨다.
Spring 프리셋의 `SpringCodingRulesTest` 도 같은 방식이다.
위반을 고치면 기준선에서 줄어든다. 기준선은 커밋해서 팀이 같은 기준으로 검사한다.

처음 도입할 때 기준선을 만드는 절차:

1. `src/test/resources/archunit.properties` 의 `freeze.store.default.allowStoreCreation` 을 `true` 로 바꾼다.
2. `./gradlew test` 를 실행한다. 기준선 파일이 생기고 테스트가 통과한다.
3. 값을 다시 `false` 로 되돌리고 `archunit_store` 와 함께 커밋한다.

- `allowStoreCreation` 은 평소에 `false` 로 둔다. 기준선 파일이 없을 때 새로 만들면 모든 위반이 조용히 통과하기 때문이다. `false` 이면 기준선이 없을 때 테스트가 실패한다.
- 기준선(`archunit_store`)을 손으로 고치거나 지우지 않는다. 테스트가 실패해서 기준선을 지우거나 줄이고 싶어질 때는 위반 코드를 고친다.
  예외는 위반 수가 그대로인 두 경우뿐이다.
  - 클래스를 옮기거나 이름을 바꿔 기준선에 적힌 경로만 바뀌면, 그 항목을 새 경로로 고친다. 기준선은 전체 경로로 기록돼 있어 그대로 두면 같은 위반이 새 위반으로 실패한다.
  - 규칙을 지우면 그 규칙의 기준선 파일과 `stored.rules` 의 줄을 함께 지운다.
- `allowStoreCreation=false` 는 기준선 파일이 통째로 없을 때만 막는다. 기준선이 이미 있을 때 **규칙을 새로 추가하거나 규칙 설명(`.because(...)` 문구 포함)을 바꾸면**
  ArchUnit 이 새 규칙으로 보고 그 시점의 위반을 모두 `archunit_store` 에 기록한다. 그래서 PR 에서는 `archunit_store` 의 diff 를 반드시 함께 리뷰한다.
  규칙을 추가하거나 설명을 바꾼 PR 에서 기준선이 늘었다면 의도한 것인지 확인한다.
- `freeze.store.default.allowStoreUpdate` 는 기본값(`true`)을 그대로 둔다. `false` 로 바꾸지 않는다. 위반을 고쳐도 기준선에서 줄지 않고 남아,
  나중에 같은 위반을 다시 만들어도 기준선에 있는 것으로 보여 조용히 통과한다.
- 규칙 설명은 실행마다 같아야 한다. 순서가 없는 `Set` 을 설명에 넣으면 실행할 때마다 새 규칙이 되어 위반이 조용히 기록된다.
