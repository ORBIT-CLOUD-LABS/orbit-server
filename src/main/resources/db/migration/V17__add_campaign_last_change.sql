-- Campaign 마지막 상태 변경 사유 (#191). 관리자의 상태 변경·수동 승격(#191)과 자동 승격·중단(#193)이 마지막 한 건을 덮어쓴다.
-- 이력 테이블은 두지 않고 지난 변경은 구조화 로그로 남긴다(#161). 아직 바꾼 적 없는 캠페인은 모두 NULL 이다.
-- 판정 수치(성공·실패 보고 수)는 자동 판정만 채운다.
--
-- 배포 중 호환: nullable 컬럼 추가라 직전 버전 코드도 그대로 돈다. 직전 코드는 이 컬럼을 모르므로 쓰지 않고, 새 컬럼과 함께
-- 추가하는 CHECK 도 모두 NULL 인 행을 통과시킨다. 롤링 배포 중 직전 코드가 바꾼 상태는 사유가 남지 않고 로그에만 남는다.
ALTER TABLE campaign
    ADD COLUMN last_change_action        VARCHAR(20) NULL,
    ADD COLUMN last_change_trigger       VARCHAR(10) NULL,
    ADD COLUMN last_changed_at           DATETIME(3) NULL,
    ADD COLUMN last_change_success_count INT         NULL,
    ADD COLUMN last_change_failure_count INT         NULL,
    ADD CONSTRAINT ck_campaign_last_change_action
        CHECK (last_change_action IN ('PROMOTED', 'PAUSED', 'RESUMED', 'DEACTIVATED')),
    ADD CONSTRAINT ck_campaign_last_change_trigger CHECK (last_change_trigger IN ('MANUAL', 'AUTO')),
    -- 앱은 세 값이 모두 없으면 사유 없음으로 읽는다. 일부만 남아 사유가 조용히 사라지지 않게 모두 있거나 모두 없게 한다
    ADD CONSTRAINT ck_campaign_last_change_complete CHECK (
        (last_change_action IS NULL AND last_change_trigger IS NULL AND last_changed_at IS NULL)
        OR (last_change_action IS NOT NULL AND last_change_trigger IS NOT NULL AND last_changed_at IS NOT NULL)),
    -- 판정 수치는 자동 변경에만 둘 다 있다 (CampaignChange)
    ADD CONSTRAINT ck_campaign_last_change_verdict CHECK (
        (last_change_trigger = 'AUTO' AND last_change_success_count IS NOT NULL AND last_change_failure_count IS NOT NULL)
        OR ((last_change_trigger IS NULL OR last_change_trigger = 'MANUAL')
            AND last_change_success_count IS NULL AND last_change_failure_count IS NULL));
