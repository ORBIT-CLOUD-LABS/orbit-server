-- Vehicle State: 차량이 체크인으로 알려 준 업데이트 진행 상태 (#268)
-- 차량은 다운로드·설치 중에도 체크인하므로, 결과(update_result)가 오기 전에도 업데이트 중인 차량을 대기 중인 차량과 구분한다.
-- 체크인마다 덮어쓰고, 진행 상태를 보내지 않은 구버전 차량과 모르는 값을 보낸 차량은 NULL(알 수 없음)로 둔다.
--
-- update_progress      : IDLE, DOWNLOADING, INSTALLING. 차량 에이전트의 내부 상태와 같은 값이다
-- progress_campaign_id : 받거나 설치하는 중인 캠페인 ID.
--                        차량이 보낸 값을 그대로 둔다. FK 를 걸면 없는 캠페인 ID 를 보낸 차량의 체크인 전체가 실패하기 때문이다
--
-- 배포 중 호환: nullable 컬럼만 추가하므로 직전 버전 코드도 그대로 돈다. 직전 코드의 체크인은 이 컬럼들을 바꾸지 않는다.
ALTER TABLE vehicle_state
    ADD COLUMN update_progress      VARCHAR(20) NULL,
    ADD COLUMN progress_campaign_id BIGINT      NULL,
    ADD CONSTRAINT ck_vehicle_state_update_progress CHECK (
        update_progress IN ('IDLE', 'DOWNLOADING', 'INSTALLING')),
    -- 대기 중이거나 알 수 없는 차량에 캠페인이 남으면 그 캠페인을 받는 중으로 보인다.
    -- CHECK 는 결과가 NULL 이면 통과시키므로, 진행 단계가 NULL 일 때 IN 이 NULL 이 되지 않게 IS NOT NULL 을 먼저 따진다
    ADD CONSTRAINT ck_vehicle_state_progress_campaign CHECK (
        progress_campaign_id IS NULL
        OR (update_progress IS NOT NULL AND update_progress IN ('DOWNLOADING', 'INSTALLING')));
