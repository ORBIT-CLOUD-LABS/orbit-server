-- CDN 퍼지 기록 (#269). 관리자가 Origin 파일을 삭제하면 그 경로를 남기고, CDN Edge 가 5초마다 받아 가 각 Pod 의 캐시 파일을 지운다.
-- 삭제한 뒤 같은 차종·버전을 다시 등록하면 같은 경로를 쓰므로, Edge 캐시에 남은 옛 파일을 차량이 받아 해시 검증에 실패하지 않게 한다.
-- Edge Pod 의 캐시는 Pod 마다 따로 있고 서버가 Pod 를 직접 부를 수 없어, 차단 목록처럼 Edge 가 받아 가는 방식으로 한다.
--
-- id           : Edge 가 어디까지 받았는지 가리키는 위치. Edge 는 마지막으로 받은 id 뒤의 기록만 받는다
-- path         : 캐시를 지울 Origin 경로. artifact.path 와 같다. 같은 경로를 여러 번 지울 수 있어 UNIQUE 를 두지 않는다
-- requested_at : 퍼지를 기록한 시각. Edge 캐시가 비활성으로 지워지는 기간이 지난 기록을 정리하는 데 쓴다
--
-- 배포 중 호환: 새 테이블만 추가하므로 직전 버전 코드도 그대로 돈다.
CREATE TABLE cdn_purge (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    path         VARCHAR(500) NOT NULL,
    requested_at DATETIME(3)  NOT NULL,
    INDEX idx_cdn_purge_requested_at (requested_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
