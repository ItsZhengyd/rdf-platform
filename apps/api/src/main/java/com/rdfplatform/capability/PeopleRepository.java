package com.rdfplatform.capability;

import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.capability.CapabilityModels.Capability;
import static com.rdfplatform.capability.CapabilityModels.Person;

@Repository
public class PeopleRepository {
    private static final TypeReference<List<Capability>> CAPABILITIES = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> ROLES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public PeopleRepository(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public List<Person> findAll() {
        return jdbc.sql("""
                select id, uri, name, title, active, daily_capacity,
                       capabilities::text as capabilities, role_bindings::text as role_bindings
                from people where workspace_id = :workspaceId order by name
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new Person(
                        rs.getObject("id", UUID.class),
                        rs.getString("uri"),
                        rs.getString("name"),
                        rs.getString("title"),
                        rs.getBoolean("active"),
                        rs.getBigDecimal("daily_capacity"),
                        json.read(rs.getString("capabilities"), CAPABILITIES),
                        json.read(rs.getString("role_bindings"), ROLES)
                ))
                .list();
    }

    public Person findById(UUID id) {
        return findAll().stream()
                .filter(person -> person.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new PlatformException(404, "PERSON_NOT_FOUND", "人员不存在"));
    }
}
