package com.orbit.server.domain.artifact.domain.event;

import com.orbit.server.domain.artifact.domain.ArtifactFile;

/**
 * 관리자가 Origin 파일을 삭제했다. 삭제가 커밋된 뒤 Origin 저장소의 파일을 지우고(#239), 삭제와 같은 트랜잭션에서 Edge 캐시 퍼지를 기록하는
 * 데(#269) 쓴다.
 *
 * @param artifactId 삭제한 Artifact ID
 * @param file 지울 Origin 파일의 위치. 행이 지워진 뒤라 다시 읽을 수 없어 이벤트에 담는다
 */
public record ArtifactDeleted(Long artifactId, ArtifactFile file) {}
