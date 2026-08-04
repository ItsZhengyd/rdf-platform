package com.rdfplatform;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTest {
    @Test
    void moduleDependenciesAreValid() {
        ApplicationModules.of(RdfPlatformApplication.class).verify();
    }
}
