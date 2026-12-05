-- Vehicle: 생산 공장(factory, V10)의 DEFAULT 'UNKNOWN' 을 없앤다 (#182)
-- V10 은 factory 를 모르는 직전 버전 코드의 차량 INSERT 가 실패하지 않도록 한 릴리스 동안만 DEFAULT 를 두었다.
-- 등록 API 는 factory 를 항상 넣으므로, 이제 API 를 거치지 않은 INSERT 가 조용히 'UNKNOWN' 으로 들어가지 않고 실패하게 한다.
-- 이미 'UNKNOWN' 으로 채운 행은 그대로 두며, 다음 재등록 때 실제 값으로 갱신된다.
--
-- [배포 전 확인] 모든 클러스터(Main·Sub)가 V10 을 포함한 릴리스(2.0.0 이상)로 바뀐 뒤에 배포한다.
-- 그 전 버전 파드가 남아 있거나 그 버전으로 롤백하면 차량 등록 INSERT 가 "doesn't have a default value" 로 실패한다.
--
-- 배포 중 호환: 2.0.0 이상 코드는 등록할 때 factory 를 항상 넣으므로 직전 버전 코드도 그대로 돈다.
ALTER TABLE vehicle
    ALTER COLUMN factory DROP DEFAULT;
