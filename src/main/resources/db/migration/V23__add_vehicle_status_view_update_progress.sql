-- Vehicle Status: 대시보드 차량 상태·상세·SSE 에 업데이트 진행 상태 추가 (#268)
-- V12 와 같은 이유로 이미 적용된 파일은 고치지 않고 CREATE OR REPLACE VIEW 로 바꾼다.
-- 조인과 최근 결과 선택(상관 서브쿼리)은 V12 그대로 두어, ALGORITHM = MERGE 로 SSE 의 updated_at 조건이 계속 인덱스를 타게 한다.
-- 컬럼은 끝에 더하기만 하므로 이 컬럼을 모르는 직전 버전 코드도 그대로 뷰를 읽는다.
--
-- update_progress      : 차량이 마지막 체크인에서 알려 준 진행 단계 (vehicle_state.update_progress, V22). 알 수 없으면 NULL
-- progress_campaign_id : 받거나 설치하는 중인 캠페인 ID (vehicle_state.progress_campaign_id, V22).
--                        campaign_id 는 최근 결과의 캠페인이라 이름을 나눈다
CREATE OR REPLACE ALGORITHM = MERGE VIEW vehicle_status AS
SELECT v.external_id,
       v.model,
       s.current_version,
       s.last_seen_at,
       s.updated_at,
       r.campaign_id,
       r.result,
       r.failure_reason,
       s.latitude,
       s.longitude,
       s.location_updated_at,
       s.assigned_edge_id,
       r.edge_id AS downloaded_edge_id,
       v.hw_version,
       v.region,
       r.failure_detail,
       r.finished_at,
       v.factory,
       s.update_progress,
       s.progress_campaign_id
FROM vehicle v
    JOIN vehicle_state s ON s.vehicle_id = v.id
    LEFT JOIN update_result r ON r.id = (
        SELECT latest.id
        FROM update_result latest
        WHERE latest.vehicle_id = v.id
        ORDER BY latest.reported_at DESC, latest.id DESC
        LIMIT 1
    );
