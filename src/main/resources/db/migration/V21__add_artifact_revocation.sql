-- Artifact 폐기 상태 (#220). 잘못 배포한 파일을 관리자가 폐기하면 이후 매니페스트 발급과 캠페인 등록에서 뺀다.
-- 캠페인·설치 이력이 파일을 참조하고 원인 분석에도 파일이 필요하므로 행을 지우지 않고 상태만 바꾼다.
-- 폐기는 되돌리지 않는다. 복구는 정상 버전 내용을 더 높은 버전으로 다시 등록해 새 캠페인으로 배포한다.
--
-- revoked_at    : 폐기한 시각. 폐기 API 를 처리한 서버 시각이다
-- revoke_reason : 관리자가 적은 폐기 사유
--
-- 배포 중 호환: 기본값이 있는 컬럼과 nullable 컬럼만 추가하므로 직전 버전 코드도 그대로 돈다.
-- 직전 코드는 이 컬럼들을 모르고 등록할 때 넣지 않으므로 새 행은 AVAILABLE 로 들어가 CHECK 를 통과한다.
ALTER TABLE artifact
    ADD COLUMN status        VARCHAR(20)  NOT NULL DEFAULT 'AVAILABLE',
    ADD COLUMN revoked_at    DATETIME(3)  NULL,
    ADD COLUMN revoke_reason VARCHAR(200) NULL,
    ADD CONSTRAINT ck_artifact_status CHECK (status IN ('AVAILABLE', 'REVOKED')),
    -- 앱은 폐기 시각과 사유를 함께 기록한다. 폐기 상태인데 사유가 비거나, 사용 가능한데 폐기 정보가 남지 않게 한다
    ADD CONSTRAINT ck_artifact_revocation CHECK (
        (status = 'AVAILABLE' AND revoked_at IS NULL AND revoke_reason IS NULL)
        OR (status = 'REVOKED' AND revoked_at IS NOT NULL AND revoke_reason IS NOT NULL));
