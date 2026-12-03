-- Vehicle: 차량 등록 때 받는 생산 공장 (#159)
-- 캠페인 대상 조건(campaign_target_factory, V11)으로 쓴다. 값 형식은 model·hw_version·region 과 같은 자유 문자열 50자 이하다.
--
-- 이미 등록된 차량은 공장을 알 수 없어 'UNKNOWN' 으로 채운다. #159 에서 정한 값이며, 다음 재등록 때 실제 값으로 갱신된다.
-- 그 전까지는 공장 조건이 있는 캠페인의 대상에서 빠지고, 공장 조건이 없는 캠페인에는 그대로 대상이다.
--
-- DEFAULT 는 기존 행을 채우는 데 더해, 롤링 배포·롤백 중 이 컬럼을 모르는 직전 버전 코드가 factory 없이 차량을 INSERT 해도
-- 실패하지 않게 한다. 그래서 이 릴리스에서는 남겨 두고, 모든 클러스터가 이 릴리스로 바뀐 뒤 다음 릴리스에서 제거한다. (#182)
ALTER TABLE vehicle
    ADD COLUMN factory VARCHAR(50) NOT NULL DEFAULT 'UNKNOWN';
