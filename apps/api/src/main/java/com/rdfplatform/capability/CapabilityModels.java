package com.rdfplatform.capability;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CapabilityModels {
    private CapabilityModels() {
    }

    public record Capability(String code, String label, int level, boolean confirmed) {
    }

    public record Person(
            UUID id,
            String uri,
            String name,
            String title,
            boolean active,
            BigDecimal dailyCapacity,
            List<Capability> capabilities,
            List<Map<String, Object>> roleBindings
    ) {
    }
}
