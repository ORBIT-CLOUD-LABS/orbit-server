-- Vehicle Status: 대시보드 차량 상세에 생산 공장 추가 (#159)
-- V7 과 같은 이유로 이미 적용된 파일은 고치지 않고 CREATE OR REPLACE VIEW 로 바꾼다.
-- 조인과 최근 결과 선택(상관 서브쿼리)은 V7 그대로 두어, ALGORITHM = MERGE 로 SSE 의 updated_at 조건이 계속 인덱스를 타게 한다.
-- 컬럼은 끝에 더하기만 하므로 이 컬럼을 모르는 직전 버전 코드도 그대로 뷰를 읽는다.
--
-- factory : 차량 등록 때 받은 생산 공장 (vehicle, V10). 공장을 받기 전에 등록한 차량은 재등록 전까지 UNKNOWN 이다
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
       v.factory
FROM vehicle v
    JOIN vehicle_state s ON s.vehicle_id = v.id
    LEFT JOIN update_result r ON r.id = (
        SELECT latest.id
        FROM update_result latest
        WHERE latest.vehicle_id = v.id
        ORDER BY latest.reported_at DESC, latest.id DESC
        LIMIT 1
    );
