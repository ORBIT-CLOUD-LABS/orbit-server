package com.orbit.server.domain.campaign.dto.result;

/** 카나리 자동 판정 한 번이 캠페인에 반영한 결과. 판정을 부른 컨텍스트가 캠페인 domain 을 참조하지 않고 지표로 세도록 돌려준다. (#193) */
public enum RolloutJudgeOutcome {
    /** 다음 단계로 승격했다 */
    PROMOTED,
    /** 실패율이 기준을 넘어 일시 중지했다 */
    HALTED,
    /** 바꾸지 않았다. 조건 미충족이거나, 판정하는 사이 다른 쪽이 먼저 단계·상태를 바꾸거나 캠페인을 삭제했다(#239) */
    STAYED
}
