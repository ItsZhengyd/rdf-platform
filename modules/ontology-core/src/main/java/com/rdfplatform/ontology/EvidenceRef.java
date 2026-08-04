package com.rdfplatform.ontology;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Provenance carried by every machine-extracted candidate fact.
 */
public record EvidenceRef(
        ResourceUri artifactUri,
        String locator,
        String excerpt,
        String extractorVersion,
        String modelId,
        String promptVersion,
        BigDecimal confidence,
        Instant createdAt
) {
    public EvidenceRef {
        Objects.requireNonNull(artifactUri, "artifactUri");
        requireText(locator, "locator");
        requireText(excerpt, "excerpt");
        requireText(extractorVersion, "extractorVersion");
        requireText(modelId, "modelId");
        requireText(promptVersion, "promptVersion");
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(createdAt, "createdAt");
        if (confidence.compareTo(BigDecimal.ZERO) < 0 || confidence.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
