package com.orbit.server.domain.vehicle.service;

import com.orbit.server.domain.vehicle.domain.Vehicle;
import com.orbit.server.domain.vehicle.domain.VehicleExternalId;
import com.orbit.server.domain.vehicle.exception.VehicleErrorCode;
import com.orbit.server.domain.vehicle.repository.VehicleRepository;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.error.InvalidValueException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 등록한 차량을 삭제한다. 부하테스트로 등록한 차량처럼 더 이상 두지 않을 차량을 관리자가 정리하는 데 쓴다. (#213)
 *
 * <p>운행을 끝낸 실제 차량을 기록으로 남기는 용도가 아니다. 차량에 딸린 데이터를 모두 지우므로 그 차량이 속했던 캠페인의 집계도 바뀐다.
 */
@Service
@RequiredArgsConstructor
public class VehicleDeletionService {

    private final VehicleRepository vehicleRepository;

    /**
     * 차량과 그 차량의 토큰·현재 상태·업데이트 결과·업데이트 이벤트를 함께 삭제한다. 삭제한 뒤 같은 식별자로 등록하면 새 차량이 된다.
     *
     * @param vehicleId 차량이 보내는 식별자
     * @throws InvalidValueException 식별자가 비어 있거나 64자를 넘는 경우
     * @throws BusinessException 차량이 없으면 VEHICLE_NOT_FOUND
     */
    // 딸린 데이터는 다른 컨텍스트의 테이블이라 여기서 지우지 않고 vehicle 을 참조하는 FK 의 ON DELETE CASCADE 에 맡긴다.
    // 같은 차량의 재등록과 겹쳐도 토큰 발급과 삭제가 엇갈리지 않도록 재등록과 같은 행 잠금을 잡는다
    @Transactional
    public void delete(String vehicleId) {
        Vehicle vehicle = vehicleRepository
                .lockByExternalId(new VehicleExternalId(vehicleId))
                .orElseThrow(() -> new BusinessException(VehicleErrorCode.VEHICLE_NOT_FOUND));
        vehicleRepository.delete(vehicle);
    }
}
