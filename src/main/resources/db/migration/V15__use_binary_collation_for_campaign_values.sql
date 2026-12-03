-- 캠페인 대상 값과 카나리 우선 값을 앱과 같은 규칙으로 비교한다 (#184)
-- 앱은 차량의 HW 버전·지역·생산 공장을 대상 값과 정확히 비교한다(CampaignTarget.includes, 대소문자·악센트·공백 구분).
-- 그런데 대상 컬렉션 테이블은 utf8mb4_0900_ai_ci 라 대소문자·악센트만 다른 값("KR"/"kr")을 PK 중복으로 보고,
-- 카나리 우선 값(V14)의 utf8mb4_bin 은 PAD SPACE 라 끝 공백만 다른 값("KR"/"KR ")을 PK 중복으로 봐 등록이 500 으로 실패했다.
-- 그래서 값을 그대로 비교하는 NO PAD 정렬 규칙 utf8mb4_0900_bin 으로 맞춘다. 값은 정규화하지 않는다.
--
-- vehicle 의 hw_version·region·factory 는 SQL 에서 비교하지 않고 앱이 정확히 비교하므로 그대로 둔다.
--
-- 배포 중 호환: 같다고 보는 범위를 좁히기만 하므로 기존 행이 새 PK 를 어기지 않아 데이터 정리가 필요 없다.
-- ddl-auto: validate 는 정렬 규칙을 보지 않으므로 직전 버전 코드도 이 스키마에서 그대로 돈다.
-- PK 컬럼의 정렬 규칙을 바꾸면 테이블을 복사하지만, 관리자가 등록한 캠페인 수만큼만 있는 작은 테이블이다.
ALTER TABLE campaign_target_hw_version
    MODIFY hw_version VARCHAR(50) COLLATE utf8mb4_0900_bin NOT NULL;

ALTER TABLE campaign_target_region
    MODIFY region VARCHAR(50) COLLATE utf8mb4_0900_bin NOT NULL;

ALTER TABLE campaign_target_factory
    MODIFY factory VARCHAR(50) COLLATE utf8mb4_0900_bin NOT NULL;

ALTER TABLE campaign_rollout_priority
    MODIFY priority_value VARCHAR(50) COLLATE utf8mb4_0900_bin NOT NULL;
