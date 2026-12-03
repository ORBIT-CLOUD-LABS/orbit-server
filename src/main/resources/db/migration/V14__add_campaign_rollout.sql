-- Campaign 카나리 정책과 진행 단계 (#189). 정책이 없는 캠페인은 rollout_* 컬럼이 모두 NULL 이고 지금처럼 대상 전체에 배포한다.
-- 상태 변경과 단계 승격을 한 행에서 조건부로 갱신할 수 있도록(#193) 별도 테이블이 아닌 campaign 컬럼에 둔다.
--
-- nullable 컬럼과 테이블 추가만 하므로 직전 버전 코드도 이 스키마에서 그대로 돈다. CHECK 도 NULL 을 통과시키므로
-- 정책을 모르는 직전 코드의 INSERT 가 실패하지 않는다. 다만 직전 코드는 정책을 모르므로, 롤링 배포 중 아직 바뀌지 않은 Pod 나
-- 롤백한 Pod 는 정책이 있는 캠페인도 대상 전체에 배포한다. 대상 판정에 단계를 반영하는 #190 이 모든 클러스터에 배포돼 안정될
-- 때까지 정책이 있는 캠페인은 만들지 않는다.
ALTER TABLE campaign
    ADD COLUMN rollout_selection             VARCHAR(20) NULL,
    ADD COLUMN rollout_promotion             VARCHAR(10) NULL,
    ADD COLUMN rollout_auto_min_success_rate INT         NULL,
    ADD COLUMN rollout_auto_min_report_count INT         NULL,
    ADD COLUMN rollout_auto_min_wait_minutes INT         NULL,
    ADD COLUMN rollout_halt_max_failure_rate INT         NULL,
    ADD COLUMN rollout_halt_min_report_count INT         NULL,
    ADD COLUMN rollout_current_stage         INT         NULL,
    ADD COLUMN rollout_stage_started_at      DATETIME(3) NULL,
    ADD CONSTRAINT ck_campaign_rollout_selection
        CHECK (rollout_selection IN ('RATIO', 'REGION_PRIORITY', 'FACTORY_PRIORITY')),
    ADD CONSTRAINT ck_campaign_rollout_promotion CHECK (rollout_promotion IN ('MANUAL', 'AUTO')),
    -- 앱은 진행 시각이 없으면 정책 없는 캠페인으로 읽는다(CampaignRollout.isEmpty). 필수 값이 일부만 남아 정책이 조용히 사라지지 않게
    -- 모두 있거나 모두 없게 한다. 직전 코드는 모두 NULL 로 쓰므로 통과한다
    ADD CONSTRAINT ck_campaign_rollout_complete CHECK (
        (rollout_selection IS NULL AND rollout_promotion IS NULL
            AND rollout_current_stage IS NULL AND rollout_stage_started_at IS NULL)
        OR (rollout_selection IS NOT NULL AND rollout_promotion IS NOT NULL
            AND rollout_current_stage IS NOT NULL AND rollout_stage_started_at IS NOT NULL));

-- 카나리 단계별 누적 비율(%). stage_order 는 0 부터 센다.
CREATE TABLE campaign_rollout_stage (
    campaign_id        BIGINT NOT NULL,
    stage_order        INT    NOT NULL,
    cumulative_percent INT    NOT NULL,
    PRIMARY KEY (campaign_id, stage_order),
    CONSTRAINT fk_campaign_rollout_stage_campaign FOREIGN KEY (campaign_id) REFERENCES campaign (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 우선 선정 방식에서 먼저 채울 지역·공장. 어느 쪽인지는 campaign.rollout_selection 이 정한다. 비율 방식이면 행이 없다.
-- 앱은 지역·공장을 대소문자까지 정확히 비교하므로, PK 가 대소문자만 다른 값을 중복으로 보지 않게 utf8mb4_bin 으로 둔다.
CREATE TABLE campaign_rollout_priority (
    campaign_id    BIGINT      NOT NULL,
    priority_value VARCHAR(50) COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (campaign_id, priority_value),
    CONSTRAINT fk_campaign_rollout_priority_campaign FOREIGN KEY (campaign_id) REFERENCES campaign (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
