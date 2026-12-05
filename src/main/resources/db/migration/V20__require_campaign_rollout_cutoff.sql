-- 카나리 현재 단계의 버킷 경계(V16)를 정책 있는 캠페인의 필수 값으로 만든다 (#201)
-- V16 은 경계를 모르는 직전 버전 코드의 INSERT 가 실패하지 않도록 한 릴리스 동안 경계를 비워 둘 수 있게 했고,
-- 앱은 경계가 비면 현재 단계 비율로 판정했다. 이제 DB 가 경계를 보장하므로 앱은 그 분기를 두지 않는다.
--
-- [배포 전 확인] 모든 클러스터(Main·Sub)가 V16 을 포함한 릴리스(2.1.0 이상)로 바뀐 뒤에 배포한다.
-- 그 전 버전 파드가 남아 있거나 그 버전으로 롤백하면 정책 있는 캠페인 INSERT 가 CHECK 위반으로 실패한다.
--
-- 배포 중 호환: 2.1.0 이상 코드는 정책 있는 캠페인을 만들고 승격할 때 경계를 항상 넣으므로 직전 버전 코드도 그대로 돈다.

-- 경계 없이 남은 정책 캠페인(V16 뒤 아직 바뀌지 않은 Pod 가 만든 캠페인)은 앱이 하던 판정과 같게 현재 단계 비율로 채운다.
-- stage_order 는 0 부터, rollout_current_stage 는 1 부터 센다. 1% = 10,000 버킷이다.
UPDATE campaign c
    JOIN campaign_rollout_stage s
        ON s.campaign_id = c.id AND s.stage_order = c.rollout_current_stage - 1
SET c.rollout_priority_cutoff = COALESCE(c.rollout_priority_cutoff, s.cumulative_percent * 10000),
    c.rollout_general_cutoff  = COALESCE(c.rollout_general_cutoff, s.cumulative_percent * 10000)
WHERE c.rollout_selection IS NOT NULL
  AND (c.rollout_priority_cutoff IS NULL OR c.rollout_general_cutoff IS NULL);

-- MySQL 은 CHECK 를 고칠 수 없어 지우고 다시 만든다. 직전 단계 경계(V18)는 첫 단계에서 비므로 넣지 않는다
ALTER TABLE campaign
    DROP CHECK ck_campaign_rollout_complete;

ALTER TABLE campaign
    ADD CONSTRAINT ck_campaign_rollout_complete CHECK (
        (rollout_selection IS NULL AND rollout_promotion IS NULL
            AND rollout_current_stage IS NULL AND rollout_stage_started_at IS NULL
            AND rollout_priority_cutoff IS NULL AND rollout_general_cutoff IS NULL)
        OR (rollout_selection IS NOT NULL AND rollout_promotion IS NOT NULL
            AND rollout_current_stage IS NOT NULL AND rollout_stage_started_at IS NOT NULL
            AND rollout_priority_cutoff IS NOT NULL AND rollout_general_cutoff IS NOT NULL));
