package com.rdfplatform.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.util.UUID;

@ConfigurationProperties("rdf-platform")
public record PlatformProperties(
        String workspaceId,
        String workerBaseUrl,
        Path uploadDirectory,
        DevAuth devAuth
) {
    public record DevAuth(boolean enabled, UUID userId) {
    }
}
