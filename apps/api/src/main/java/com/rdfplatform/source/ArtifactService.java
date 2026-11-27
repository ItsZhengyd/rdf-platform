package com.rdfplatform.source;

import com.rdfplatform.project.ProjectAccessService;
import com.rdfplatform.semantic.OutboxService;
import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import com.rdfplatform.shared.WorkerClient;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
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
    private final ProjectAccessService projectAccess;
    private final OutboxService outbox;
    private final TransactionTemplate transactions;
    private final Tika tika = new Tika();

    public ArtifactService(
            ArtifactRepository repository,
            PlatformProperties properties,
            WorkerClient worker,
            AuditLog audit,
            ProjectAccessService projectAccess,
            OutboxService outbox,
            TransactionTemplate transactions
    ) {
        this.repository = repository;
        this.properties = properties;
        this.worker = worker;
        this.audit = audit;
        this.projectAccess = projectAccess;
        this.outbox = outbox;
        this.transactions = transactions;
        tika.setMaxStringLength(500_000);
    }

    public Artifact upload(UUID projectId, MultipartFile file, UUID actorId) {
        projectAccess.requireActive(projectId, actorId);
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
            var existing = repository.findByHash(projectId, sha256);
            if (existing.isPresent()) {
                return existing.get();
            }
            Files.createDirectories(properties.uploadDirectory());
            Path path = properties.uploadDirectory().resolve(UUID.randomUUID() + extension(filename));
            Files.write(path, content, StandardOpenOption.CREATE_NEW);
            try {
                PersistedArtifact persisted = transactions.execute(status -> {
                    var inserted = repository.insertIfAbsent(
                            projectId,
                            filename,
                            file.getContentType() == null ? "application/octet-stream" : file.getContentType(),
                            sha256,
                            path,
                            actorId
                    );
                    if (inserted.isEmpty()) {
                        return new PersistedArtifact(
                                repository.findByHash(projectId, sha256).orElseThrow(),
                                false
                        );
                    }
                    Artifact artifact = inserted.get();
                    audit.append(artifact.uri(), "ARTIFACT_UPLOADED", actorId, Map.of("filename", filename));
                    outbox.append(
                            artifact.uri(),
                            1,
                            "ARTIFACT_UPLOADED",
                            projectId,
                            Map.of("filename", filename)
                    );
                    return new PersistedArtifact(artifact, true);
                });
                if (persisted == null) {
                    throw new IllegalStateException("Artifact transaction returned no result");
                }
                if (!persisted.created()) {
                    deleteQuietly(path);
                }
                return persisted.artifact();
            } catch (RuntimeException exception) {
                deleteQuietly(path);
                throw exception;
            }
        } catch (IOException exception) {
            throw new PlatformException(500, "ARTIFACT_STORAGE_FAILED", "材料保存失败");
        }
    }

    public Artifact replace(UUID artifactId, MultipartFile file, boolean forceRename, UUID actorId) {
        Artifact existing = repository.find(artifactId);
        projectAccess.requireActive(existing.projectId(), actorId);

        if (file.isEmpty() || file.getOriginalFilename() == null) {
            throw new PlatformException(400, "EMPTY_ARTIFACT", "请选择非空材料文件");
        }
        String filename = Path.of(file.getOriginalFilename()).getFileName().toString();
        if (!isSupported(filename)) {
            throw new PlatformException(400, "UNSUPPORTED_ARTIFACT", "首期仅支持 PDF、DOCX、Markdown 和 TXT");
        }
        if (!forceRename && !filename.equals(existing.filename())) {
            throw new PlatformException(
                    409,
                    "ARTIFACT_FILENAME_MISMATCH",
                    "文件名与现有材料不一致，是否确认继续上传并修改文件名？"
            );
        }
        try {
            byte[] content = file.getBytes();
            Path path = repository.storagePath(artifactId);
            byte[] backupContent = null;
            if (Files.exists(path)) {
                backupContent = Files.readAllBytes(path);
            }

            Files.createDirectories(path.getParent());
            Files.write(path, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

            try {
                return transactions.execute(status -> {
                    Artifact artifact = repository.overwrite(
                            artifactId,
                            filename,
                            file.getContentType() == null ? "application/octet-stream" : file.getContentType(),
                            sha256(content),
                            actorId
                    );
                    audit.append(artifact.uri(), "ARTIFACT_REPLACED", actorId, Map.of("filename", filename));
                    outbox.append(
                            artifact.uri(),
                            System.currentTimeMillis(),
                            "ARTIFACT_REPLACED",
                            artifact.projectId(),
                            Map.of("filename", filename, "forceRename", forceRename)
                    );
                    return artifact;
                });
            } catch (RuntimeException exception) {
                if (backupContent == null) {
                    Files.deleteIfExists(path);
                } else {
                    Files.write(path, backupContent, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.CREATE);
                }
                throw exception;
            }
        } catch (IOException exception) {
            throw new PlatformException(500, "ARTIFACT_STORAGE_FAILED", "材料覆盖失败");
        }
    }

    public Artifact extract(UUID artifactId, UUID actorId) {
        Artifact artifact = repository.find(artifactId);
        UUID projectId = artifact.projectId();
        projectAccess.requireReadable(projectId, actorId);
        repository.markExtracting(artifactId);
        try {
            String text = tika.parseToString(repository.storagePath(artifactId));
            if (text == null || text.isBlank()) {
                throw new PlatformException(422, "NO_EXTRACTABLE_TEXT", "材料中没有可提取文本，扫描件 OCR 尚未启用");
            }
            WorkerClient.ExtractResponse response = worker.extract(
                    new WorkerClient.ExtractRequest(artifactId.toString(), artifact.filename(), text)
            );
            transactions.executeWithoutResult(status -> {
                repository.replaceCandidates(artifactId, response);
                repository.markReady(artifactId, text);
                audit.append(
                        artifact.uri(),
                        "TASK_CANDIDATES_EXTRACTED",
                        actorId,
                        Map.of("count", response.candidates().size(), "modelId", response.modelId())
                );
                outbox.append(
                        artifact.uri(),
                        System.currentTimeMillis(),
                        "TASK_CANDIDATES_EXTRACTED",
                        projectId,
                        Map.of("count", response.candidates().size())
                );
            });
            return repository.find(artifactId);
        } catch (PlatformException exception) {
            repository.markFailed(artifactId, exception.getMessage());
            throw exception;
        } catch (Exception exception) {
            repository.markFailed(artifactId, "材料解析失败");
            throw new PlatformException(422, "ARTIFACT_EXTRACTION_FAILED", "材料解析失败");
        }
    }

    public List<Candidate> candidates(UUID artifactId, UUID actorId) {
        Artifact artifact = repository.find(artifactId);
        projectAccess.requireReadable(artifact.projectId(), actorId);
        return repository.candidates(artifactId);
    }

    public Candidate updateCandidate(
            UUID candidateId,
            ArtifactRepository.UpdateCandidate update,
            UUID actorId
    ) {
        UUID projectId = repository.projectIdForCandidate(candidateId);
        projectAccess.requireReadable(projectId, actorId);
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

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A failed cleanup must not hide the original storage or transaction error.
        }
    }

    private record PersistedArtifact(Artifact artifact, boolean created) {
    }
}
