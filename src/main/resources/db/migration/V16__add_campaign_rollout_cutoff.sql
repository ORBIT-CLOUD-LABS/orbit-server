-- 카나리 현재 단계의 버킷 경계 (#190). 체크인은 차량의 해시 버킷(0~999,999)이 경계보다 작으면 현재 단계에 포함한다.
-- 우선 선정 방식은 우선 그룹과 나머지 차량의 경계가 다르고, 비율 방식은 둘이 같다. 단계가 시작될 때 대상 수로 계산해 두므로
-- 체크인 경로에서 집계하지 않는다. 대상 수 대신 경계를 두는 이유는 단계 사이에 차량이 늘어도 경계를 낮추지 않아
-- 이미 포함된 차량이 빠지지 않게 하려는 것이다.
--
-- 배포 중 호환: nullable 컬럼 추가라 직전 버전 코드도 그대로 돈다. 정책 있는 캠페인의 경계가 비는 경우
-- (이 마이그레이션 뒤 아직 바뀌지 않은 Pod 가 만든 캠페인)는 앱이 현재 단계 비율로 판정한다(CampaignRollout).
-- 제약 추가는 두 번의 릴리스로 나눠야 하므로 ck_campaign_rollout_complete 에는 넣지 않는다.
ALTER TABLE campaign
    ADD COLUMN rollout_priority_cutoff INT NULL,
    ADD COLUMN rollout_general_cutoff  INT NULL;

-- 이미 있는 정책 캠페인(#189 만 배포된 환경)은 대상 수를 모르므로 현재 단계 비율을 두 경계에 같게 채운다.
-- 우선 방식이어도 현재 단계는 비율 방식처럼 판정되고, 다음 단계부터 대상 수로 계산한 경계를 쓴다.
-- stage_order 는 0 부터, rollout_current_stage 는 1 부터 센다. 1% = 10,000 버킷이다.
UPDATE campaign c
    JOIN campaign_rollout_stage s
        ON s.campaign_id = c.id AND s.stage_order = c.rollout_current_stage - 1
SET c.rollout_priority_cutoff = s.cumulative_percent * 10000,
    c.rollout_general_cutoff  = s.cumulative_percent * 10000
WHERE c.rollout_selection IS NOT NULL;
