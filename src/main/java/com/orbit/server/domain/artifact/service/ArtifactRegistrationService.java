package com.orbit.server.domain.artifact.service;

import com.orbit.server.domain.artifact.domain.Artifact;
import com.orbit.server.domain.artifact.domain.ArtifactFile;
import com.orbit.server.domain.artifact.domain.ArtifactRelease;
import com.orbit.server.domain.artifact.domain.ArtifactSignature;
import com.orbit.server.domain.artifact.domain.FirmwareSignaturePayload;
import com.orbit.server.domain.artifact.dto.command.RegisterArtifactCommand;
import com.orbit.server.domain.artifact.dto.result.ArtifactRegistrationResult;
import com.orbit.server.domain.artifact.exception.ArtifactErrorCode;
import com.orbit.server.domain.artifact.exception.OriginUploadException;
import com.orbit.server.domain.artifact.repository.ArtifactRepository;
import com.orbit.server.domain.artifact.service.signature.FirmwareSignatureVerifier;
import com.orbit.server.global.error.BusinessException;
import com.orbit.server.global.logging.LogKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 관리자가 올린 업데이트 파일을 Origin 에 저장하고 Artifact 로 등록한다. (ORIGIN-REQ-001 / ORIGIN-POL-001)
 *
 * <p>메서드 전체를 트랜잭션으로 묶지 않는다. 수백 MB 파일의 해시 계산과 업로드 동안 DB 커넥션을 붙잡지 않기 위해서다. 쓰기는
 * 마지막 저장 한 번뿐이라 Repository 의 기본 트랜잭션으로 충분하다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArtifactRegistrationService {

    private final ArtifactRepository artifactRepository;
    private final OriginStorage originStorage;
    private final FirmwareSignatureVerifier signatureVerifier;

    /**
     * 중복 확인 → 서명 형식·키 버전 확인 → 해시 계산·비교 → 펌웨어 서명 검증 → Origin 업로드 → 저장 순서로 등록한다. 어느 단계에서든
     * 실패하면 Artifact 를 저장하지 않으므로 캠페인에 연결할 수 없다.
     *
     * @param command 등록 요청
     * @return 등록한 Artifact 의 ID 와 파일 정보
     * @throws BusinessException 같은 차종에 비교 규칙상 같은 버전({@code 1.0}·{@code 1.0.0})이 있으면 ARTIFACT_VERSION_EXISTS,
     *     해시가 다르면 HASH_MISMATCH, 서명·키 버전이 없거나 서명이 맞지 않으면 SIGNATURE_INVALID
     * @throws OriginUploadException Origin 업로드에 실패한 경우
     */
    public ArtifactRegistrationResult register(RegisterArtifactCommand command) {
        ArtifactRelease release = command.release();
        // 이미 등록된 버전이면 큰 파일을 읽고 올리기 전에 끝낸다. 동시에 이 확인을 통과한 요청은 Origin 의 조건부 쓰기가 막는다
        requireNewRelease(release);
        // 서명이 빠졌거나 형식이 틀린 요청은 큰 파일의 해시를 계산하기 전에 끝낸다
        ArtifactSignature signature = signatureVerifier.parse(command.signature(), command.keyId());
        ArtifactFile file = digest(command);
        requireSameSha256(file, command);
        // 서명은 서버가 계산한 해시·크기로 검증한다. 잘못 서명된 파일이 Origin 에 올라가 Edge 캐시로 퍼지지 않게 업로드 전에 한다
        signatureVerifier.verify(new FirmwareSignaturePayload(release, file), signature);
        originStorage.upload(file, command.content());
        Artifact artifact = saveOrDiscardUpload(new Artifact(release, file, signature), file);
        log.atInfo()
                .addKeyValue(LogKeys.ARTIFACT_ID, artifact.getId())
                .log(
                        "업데이트 파일을 등록했습니다: artifactId={}, model={}, version={}, sizeBytes={}, keyId={}",
                        artifact.getId(),
                        release.model(),
                        release.version(),
                        file.sizeBytes(),
                        signature.keyId());
        return ArtifactRegistrationResult.of(artifact.getId(), file, signature);
    }

    // 저장에 실패한 파일이 Origin 에 남으면 같은 경로 조건부 쓰기에 걸려 이 버전을 다시 등록할 수 없으므로 지운다
    private Artifact saveOrDiscardUpload(Artifact artifact, ArtifactFile file) {
        try {
            return artifactRepository.save(artifact);
        } catch (RuntimeException e) {
            originStorage.delete(file);
            throw e;
        }
    }

    // 표기가 달라도 비교 규칙상 같은 버전(1.0·1.0.0)은 대상 판정에서 구분되지 않으므로 이미 있는 버전으로 본다
    private void requireNewRelease(ArtifactRelease release) {
        boolean exists =
                artifactRepository.findVersionsByModel(release.model()).stream().anyMatch(release::isSameVersionAs);
        if (exists) {
            throw new BusinessException(ArtifactErrorCode.ARTIFACT_VERSION_EXISTS);
        }
    }

    private ArtifactFile digest(RegisterArtifactCommand command) {
        FileDigest digest = FileDigest.of(command.content());
        ArtifactRelease release = command.release();
        return digest.toArtifactFile(release.originPath());
    }

    private void requireSameSha256(ArtifactFile file, RegisterArtifactCommand command) {
        boolean mismatched = command.findExpectedSha256()
                .filter(expected -> !file.matchesSha256(expected))
                .isPresent();
        if (mismatched) {
            throw new BusinessException(ArtifactErrorCode.HASH_MISMATCH);
        }
    }
}
