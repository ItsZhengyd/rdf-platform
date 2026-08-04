package com.rdfplatform.shared;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class ActorProvider {
    private final PlatformProperties properties;

    public ActorProvider(PlatformProperties properties) {
        this.properties = properties;
    }

    public UUID resolve(HttpHeaders headers) {
        String actor = headers.getFirst("X-Actor-Id");
        if (actor != null && !actor.isBlank()) {
            return UUID.fromString(actor);
        }
        if (properties.devAuth().enabled()) {
            return properties.devAuth().userId();
        }
        throw new PlatformException(401, "AUTH_REQUIRED", "缺少 X-Actor-Id，且开发身份已关闭");
    }
}
