package com.orbit.server.domain.vehicle.service;

import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.dto.projection.VehicleProfile;
import com.orbit.server.domain.vehicle.dto.projection.VehicleSpecCount;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import com.orbit.server.global.error.InvalidValueException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 등록한 차량을 조회한다. 다른 컨텍스트(체크인)는 Vehicle 을 직접 읽지 않고 이 서비스로만 차량 정보를 얻는다. (VEHICLE-REQ-001)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VehicleQueryService {

    private final VehicleRepository vehicleRepository;

    /**
     * 차량 정보를 조회한다. 차량 토큰 인증을 통과한 요청에서 부른다.
     *
     * @param vehicleId 요청 경로의 차량 식별자
     * @return 차량 ID 와 대상 판정에 쓸 차량 스펙
     * @throws InvalidValueException 식별자가 비어 있거나 64자를 넘는 경우
     * @throws IllegalStateException 등록하지 않은 차량인 경우
     */
    // 토큰은 차량에 딸려 함께 삭제되므로 인증을 통과했는데 차량이 없다면 데이터가 어긋난 것이라 서버 오류로 본다.
    // 인증과 이 조회 사이에 관리자가 차량을 삭제해도 여기로 오지만(#213), 삭제는 테스트 차량 정리에 쓰므로 따로 응답을 두지 않는다
    public VehicleProfile getProfile(String vehicleId) {
        return vehicleRepository
                .findProfileByExternalId(new VehicleExternalId(vehicleId))
                .orElseThrow(() -> new IllegalStateException("인증한 차량이 등록돼 있지 않습니다: " + vehicleId));
    }

    /**
     * 이 차종의 등록 차량을 스펙 조합별로 센다. 캠페인이 카나리 단계를 시작할 때 대상 수를 세는 데 쓴다.
     *
     * @param model 차종
     * @return 차종·HW 버전·지역·생산 공장 조합별 차량 수. 값은 정확히 같아야 같은 조합이다. 차량이 없으면 빈 목록
     */
    public List<VehicleSpecCount> countBySpecOfModel(String model) {
        return vehicleRepository.countBySpecOfModel(model);
    }
}
