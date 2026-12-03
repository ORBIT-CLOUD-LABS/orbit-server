-- Campaign 대상 생산 공장 (#159). 행이 없으면 모든 생산 공장이 대상이다.
-- campaign_target_hw_version·campaign_target_region 과 같은 형태로 둔다. 값은 vehicle.factory(V10) 와 비교한다.
--
-- 테이블 추가만 하므로 직전 버전 코드도 이 스키마에서 그대로 돈다. 다만 직전 코드는 이 테이블을 모르므로,
-- 롤링 배포 중 아직 바뀌지 않은 Pod 나 롤백한 Pod 는 공장 조건을 넣은 캠페인을 모든 공장 대상으로 판정한다.
-- 그래서 모든 클러스터가 이 릴리스로 바뀌어 안정될 때까지 공장 조건이 있는 캠페인은 만들지 않는다. (#159)
CREATE TABLE campaign_target_factory (
    campaign_id BIGINT      NOT NULL,
    factory     VARCHAR(50) NOT NULL,
    PRIMARY KEY (campaign_id, factory),
    CONSTRAINT fk_campaign_target_factory_campaign FOREIGN KEY (campaign_id) REFERENCES campaign (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
