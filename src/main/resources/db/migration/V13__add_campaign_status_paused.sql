-- Campaign: 일시 중지(PAUSED) 상태를 저장할 수 있게 상태 CHECK 제약을 넓힌다 (#188)
--
-- 허용 값만 늘리므로 직전 버전 코드도 이 스키마에서 그대로 돈다. 다만 직전 코드의 CampaignStatus 는 PAUSED 를 몰라,
-- PAUSED 행이 하나라도 있으면 관리자 캠페인 목록 전체와 그 캠페인의 상세 조회·결과 보고가 실패한다.
-- (체크인은 ACTIVE 만 읽으므로 영향이 없다)
-- 그래서 아래를 지킨다.
--   - 모든 클러스터가 이 릴리스로 바뀐 뒤에만 캠페인을 일시 중지한다.
--   - 이전 버전으로 롤백하기 전에 PAUSED 캠페인을 재개하거나 비활성화한다.
--       확인: SELECT id, name FROM campaign WHERE status = 'PAUSED';
ALTER TABLE campaign
    DROP CHECK ck_campaign_status,
    ADD CONSTRAINT ck_campaign_status CHECK (status IN ('ACTIVE', 'PAUSED', 'INACTIVE'));
