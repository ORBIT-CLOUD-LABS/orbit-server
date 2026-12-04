-- 카나리 직전 단계의 버킷 경계 (#192). 승격할 때 바뀌기 전 경계를 남긴다. 첫 단계면 NULL.
-- 진행 현황과 자동 승격(#193)이 현재 단계에 "새로" 포함된 차량을 가르는 데 쓴다. 지금 대상 수로 다시 계산하면
-- 단계 사이에 대상 수가 바뀐 만큼 이전 단계 차량의 결과가 현재 단계로 섞여 자동 승격이 앞당겨질 수 있어 저장한다.
--
-- 배포 중 호환: nullable 컬럼 추가라 직전 버전 코드도 그대로 돈다. 직전 버전 코드가 승격한 캠페인은 값이 비고,
-- 앱은 그때 직전 단계를 지금 대상 수로 다시 계산한다(CampaignRollout.stageOf). 지난 경계를 알 수 없어 채우지 않는다.
ALTER TABLE campaign
    ADD COLUMN rollout_previous_priority_cutoff INT NULL,
    ADD COLUMN rollout_previous_general_cutoff  INT NULL;
