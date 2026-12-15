package com.orbit.server.domain.update.service;

import com.orbit.server.domain.update.domain.SoftwareVersion;
import com.orbit.server.domain.update.domain.VehicleLocation;
import com.orbit.server.domain.update.domain.VehicleProgress;
import com.orbit.server.domain.update.domain.VehicleState;
import com.orbit.server.domain.update.dto.command.ReportProgressCommand;
import com.orbit.server.domain.update.dto.projection.ManifestStateRow;
import com.orbit.server.domain.update.dto.result.ManifestVehicleState;
import com.orbit.server.domain.update.dto.result.ManifestVehicleState.LastLocation;
import com.orbit.server.domain.update.repository.VehicleStateRepository;
import com.orbit.server.global.error.InvalidValueException;
import com.orbit.server.global.logging.LogKeys;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차량의 현재 상태를 기록한다. 다른 컨텍스트(차량 등록)는 VehicleState 를 직접 쓰지 않고 이 서비스로만 기록한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VehicleStateService {

    private final VehicleStateRepository vehicleStateRepository;

    /**
     * 차량이 보낸 현재 버전이 기록할 수 있는 값인지 확인한다. 차량 행을 만들기 전에 실패할 요청을 걸러 낼 때 쓴다.
     *
     * @param currentVersion 차량이 보낸 현재 버전
     * @throws InvalidValueException 버전이 비어 있거나 50자를 넘거나 점으로 나눈 숫자 형식이 아닌 경우
     */
    public void validateCurrentVersion(String currentVersion) {
        new SoftwareVersion(currentVersion);
    }

    /**
     * 차량의 현재 버전을 기록한다. 처음이면 상태를 만들고, 있으면 현재 버전만 덮어쓴다. 마지막 체크인 시각은 체크인만 바꾼다.
     *
     * <p>같은 차량의 요청이 동시에 오면 상태를 두 번 만들 수 있으므로, 호출한 쪽이 차량 행을 잠근 트랜잭션 안에서 불러야 한다.
     *
     * @param vehicleId 차량 ID
     * @param currentVersion 차량이 보낸 현재 버전
     * @throws InvalidValueException 버전이 비어 있거나 50자를 넘거나 점으로 나눈 숫자 형식이 아닌 경우
     */
    // 상태를 읽지 않고 현재 버전만 UPDATE 해, 그 사이 커밋된 체크인의 마지막 체크인 시각을 되돌리지 않는다.
    // 갱신한 행이 없을 때만 상태를 만든다. 차량 행 잠금이 같은 차량의 등록을 줄 세우므로 그 사이 다른 쪽이 상태를 만들지 않는다
    @Transactional
    public void recordCurrentVersion(Long vehicleId, String currentVersion) {
        SoftwareVersion version = new SoftwareVersion(currentVersion);
        int updated = vehicleStateRepository.recordCurrentVersion(vehicleId, version);
        if (updated == 0) {
            vehicleStateRepository.save(new VehicleState(vehicleId, version));
        }
    }

    /**
     * 체크인한 차량의 현재 버전, 업데이트 진행 상태와 마지막 체크인 시각을 덮어쓴다.
     *
     * <p>진행 상태를 보내지 않았거나 모르는 값이면 알 수 없음으로 기록하고 체크인은 그대로 처리한다.
     *
     * @param vehicleId 차량 ID
     * @param currentVersion 차량이 보낸 현재 버전
     * @param progress 차량이 보낸 업데이트 진행 상태
     * @throws InvalidValueException 버전이 비어 있거나 50자를 넘거나 점으로 나눈 숫자 형식이 아닌 경우
     * @throws IllegalStateException 차량의 상태가 없는 경우
     */
    // 등록할 때 상태를 함께 만들므로 체크인한 차량에 상태가 없다면 데이터가 어긋난 것이라 서버 오류로 본다
    @Transactional
    public void recordCheckIn(Long vehicleId, String currentVersion, ReportProgressCommand progress) {
        SoftwareVersion version = new SoftwareVersion(currentVersion);
        int updated = vehicleStateRepository.recordCheckIn(vehicleId, version, toProgress(vehicleId, progress));
        if (updated == 0) {
            throw new IllegalStateException("체크인한 차량의 상태가 없습니다: " + vehicleId);
        }
    }

    // 모르는 값은 차량과 서버의 계약이 어긋난 것이라 WARN 으로 드러낸다. 차량이 보낸 원문은 길이·내용을 믿을 수 없으므로 남기지 않는다.
    // lastUpdate 와 달리 체크인마다 다시 오므로, 어긋난 차량 수만큼 체크인 주기마다 남는다
    private static VehicleProgress toProgress(Long vehicleId, ReportProgressCommand progress) {
        try {
            return progress.toProgress();
        } catch (InvalidValueException e) {
            log.atWarn()
                    .addKeyValue(LogKeys.VEHICLE_ID, vehicleId)
                    .log("모르는 업데이트 진행 상태를 알 수 없음으로 기록합니다: vehicleId={}", vehicleId);
            return VehicleProgress.UNKNOWN;
        }
    }

    /**
     * 체크인한 차량의 위치와 위치 갱신 시각을 덮어쓴다. 위치는 Edge 선택에만 쓰고 대상 판정에는 쓰지 않는다.
     *
     * <p>체크인 기록({@link #recordCheckIn})과 같은 트랜잭션에서 부르므로 상태가 있는지는 다시 확인하지 않는다.
     *
     * @param vehicleId 차량 ID
     * @param location 차량이 보낸 위치
     */
    @Transactional
    public void recordLocation(Long vehicleId, VehicleLocation location) {
        vehicleStateRepository.recordLocation(vehicleId, location);
    }

    /**
     * 매니페스트 발급에 쓸 차량 상태(현재 버전, 마지막 위치와 받은 뒤 지난 시간)를 한 번에 조회한다.
     *
     * @param vehicleId 차량 ID
     * @return 차량 상태
     * @throws IllegalStateException 차량의 상태가 없는 경우
     */
    // 등록할 때 상태를 함께 만들므로 인증을 통과한 차량에 상태가 없다면 데이터가 어긋난 것이라 서버 오류로 본다
    @Transactional(readOnly = true)
    public ManifestVehicleState getManifestState(Long vehicleId) {
        ManifestStateRow row = vehicleStateRepository
                .findManifestStateById(vehicleId)
                .orElseThrow(() -> new IllegalStateException("차량의 상태가 없습니다: " + vehicleId));
        return new ManifestVehicleState(vehicleId, new SoftwareVersion(row.currentVersion()), lastLocationOf(row));
    }

    /**
     * 매니페스트가 차량에 고른 Edge 를 기록한다.
     *
     * @param vehicleId 차량 ID
     * @param edgeId 고른 Edge 의 id. Edge 설정에서 검증된 값이다
     * @throws IllegalStateException 차량의 상태가 없는 경우
     */
    @Transactional
    public void assignEdge(Long vehicleId, String edgeId) {
        int updated = vehicleStateRepository.recordAssignedEdge(vehicleId, edgeId);
        if (updated == 0) {
            throw new IllegalStateException("Edge 를 배정할 차량의 상태가 없습니다: " + vehicleId);
        }
    }

    // 위도·경도·갱신 시각은 DB 검사 제약으로 함께 있거나 함께 없으므로 위도만 보고 위치 유무를 판단한다
    private static Optional<LastLocation> lastLocationOf(ManifestStateRow row) {
        if (row.latitude() == null) {
            return Optional.empty();
        }
        VehicleLocation location = new VehicleLocation(
                row.latitude().doubleValue(), row.longitude().doubleValue());
        return Optional.of(new LastLocation(location, Duration.of(row.locationAgeMicros(), ChronoUnit.MICROS)));
    }
}
