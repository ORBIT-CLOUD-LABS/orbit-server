package com.orbit.server.domain.update.domain;

/** 차량이 체크인으로 알려 준 업데이트 진행 단계. 차량 에이전트의 내부 상태와 같은 값이다. */
public enum UpdateProgress {
    IDLE,
    DOWNLOADING,
    INSTALLING;

    /**
     * @return 캠페인의 업데이트를 받거나 설치하는 중이면 true
     */
    public boolean isUpdating() {
        return this != IDLE;
    }
}
