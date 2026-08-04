package com.rdfplatform.ontology;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResourceUriTest {
    @Test
    void createsStableWorkspaceScopedUri() {
        var id = UUID.fromString("59ca7fd3-74a8-453f-96fe-5fc07d258a57");
        assertEquals(
                "urn:rdf-platform:workspace:default:task:59ca7fd3-74a8-453f-96fe-5fc07d258a57",
                ResourceUri.of("Default", ResourceUri.ResourceType.TASK, id).value()
        );
    }

    @Test
    void rejectsForeignNamespace() {
        assertThrows(IllegalArgumentException.class, () -> new ResourceUri("https://example.com/task/1"));
    }
}
