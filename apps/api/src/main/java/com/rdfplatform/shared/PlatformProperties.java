package com.rdfplatform.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.util.UUID;

@ConfigurationProperties("rdf-platform")
public record PlatformProperties(
        String workspaceId,
        String workerBaseUrl,
        Path uploadDirectory,
        DevAuth devAuth,
        Semantic semantic
) {
    public record DevAuth(boolean enabled, UUID userId) {
    }

    public record Semantic(
            boolean enabled,
            String fusekiBaseUrl,
            String dataset,
            long projectionDelayMs,
            int maxAttempts
    ) {
    }
}
