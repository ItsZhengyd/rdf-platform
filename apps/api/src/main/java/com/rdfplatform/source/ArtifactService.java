package com.rdfplatform.source;

import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import com.rdfplatform.shared.WorkerClient;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.source.SourceModels.Artifact;
import static com.rdfplatform.source.SourceModels.Candidate;

@Service
public class ArtifactService {
    private final ArtifactRepository repository;
    private final PlatformProperties properties;
    private final WorkerClient worker;
    private final AuditLog audit;
    private final Tika tika = new Tika();

    public ArtifactService(
            ArtifactRepository repository,
            PlatformProperties properties,
            WorkerClient worker,
            AuditLog audit
    ) {
        this.repository = repository;
        this.properties = properties;
        this.worker = worker;
        this.audit = audit;
        tika.setMaxStringLength(500_000);
    }

    public Artifact upload(UUID projectId, MultipartFile file, UUID actorId) {
        if (file.isEmpty() || file.getOriginalFilename() == null) {
            throw new PlatformException(400, "EMPTY_ARTIFACT", "请选择非空材料文件");
        }
        String filename = Path.of(file.getOriginalFilename()).getFileName().toString();
        if (!isSupported(filename)) {
            throw new PlatformException(400, "UNSUPPORTED_ARTIFACT", "首期仅支持 PDF、DOCX、Markdown 和 TXT");
        }
        try {
            byte[] content = file.getBytes();
            String sha256 = sha256(content);
            var existing = repository.findByHash(sha256);
            if (existing.isPresent()) {
                return existing.get();
            }
            Files.createDirectories(properties.uploadDirectory());
            Path path = properties.uploadDirectory().resolve(UUID.randomUUID() + extension(filename));
            Files.write(path, content, StandardOpenOption.CREATE_NEW);
            Artifact artifact = repository.insert(
                    projectId,
                    filename,
                    file.getContentType() == null ? "application/octet-stream" : file.getContentType(),
                    sha256,
                    path
            );
            audit.append(artifact.uri(), "ARTIFACT_UPLOADED", actorId, Map.of("filename", filename));
            return artifact;
        } catch (IOException exception) {
            throw new PlatformException(500, "ARTIFACT_STORAGE_FAILED", "材料保存失败");
        }
    }

    public Artifact extract(UUID artifactId, UUID actorId) {
        Artifact artifact = repository.find(artifactId);
        repository.markExtracting(artifactId);
        try {
            String text = tika.parseToString(repository.storagePath(artifactId));
            if (text == null || text.isBlank()) {
                throw new PlatformException(422, "NO_EXTRACTABLE_TEXT", "材料中没有可提取文本，扫描件 OCR 尚未启用");
            }
            WorkerClient.ExtractResponse response = worker.extract(
                    new WorkerClient.ExtractRequest(artifactId.toString(), artifact.filename(), text)
            );
            repository.replaceCandidates(artifactId, response);
            repository.markReady(artifactId, text);
            audit.append(
                    artifact.uri(),
                    "TASK_CANDIDATES_EXTRACTED",
                    actorId,
                    Map.of("count", response.candidates().size(), "modelId", response.modelId())
            );
            return repository.find(artifactId);
        } catch (PlatformException exception) {
            repository.markFailed(artifactId, exception.getMessage());
            throw exception;
        } catch (Exception exception) {
            repository.markFailed(artifactId, "材料解析失败");
            throw new PlatformException(422, "ARTIFACT_EXTRACTION_FAILED", "材料解析失败");
        }
    }

    public List<Candidate> candidates(UUID artifactId) {
        repository.find(artifactId);
        return repository.candidates(artifactId);
    }

    public Candidate updateCandidate(
            UUID candidateId,
            ArtifactRepository.UpdateCandidate update,
            UUID actorId
    ) {
        Candidate candidate = repository.update(candidateId, update);
        audit.append(
                candidate.uri(),
                "TASK_CANDIDATE_EDITED",
                actorId,
                Map.of("version", candidate.version())
        );
        return candidate;
    }

    private boolean isSupported(String filename) {
        String lower = filename.toLowerCase();
        return lower.endsWith(".pdf")
                || lower.endsWith(".docx")
                || lower.endsWith(".md")
                || lower.endsWith(".markdown")
                || lower.endsWith(".txt");
    }

    private String extension(String filename) {
        int index = filename.lastIndexOf('.');
        return index < 0 ? "" : filename.substring(index).toLowerCase();
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
