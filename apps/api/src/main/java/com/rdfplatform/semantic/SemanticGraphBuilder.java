package com.rdfplatform.semantic;

import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class SemanticGraphBuilder {
    public static final String FDE = "https://rdf-platform.local/ontology/fde#";
    public static final String PROJECT_GRAPH_PREFIX = "urn:rdf-platform:semantic:project:";

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public SemanticGraphBuilder(
            JdbcClient jdbc,
            JsonSupport json,
            PlatformProperties properties
    ) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public String projectGraphUri(UUID projectId) {
        return PROJECT_GRAPH_PREFIX + projectId;
    }

    public String vocabularyGraphUri() {
        return "urn:rdf-platform:semantic:workspace:" + properties.workspaceId() + ":vocabulary";
    }

    public Model buildProject(UUID projectId) {
        Model model = model();
        Resource project = jdbc.sql("""
                select uri, name, status from projects
                where id = :projectId and workspace_id = :workspaceId
                """)
                .param("projectId", projectId)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    Resource value = typed(model, rs.getString("uri"), "Project");
                    value.addLiteral(label(), rs.getString("name"));
                    value.addLiteral(workspaceId(), properties.workspaceId());
                    value.addLiteral(property("status"), rs.getString("status"));
                    return value;
                })
                .optional()
                .orElseThrow(() -> new PlatformException(404, "PROJECT_NOT_FOUND", "项目不存在"));

        jdbc.sql("""
                select uri, filename, status from artifacts where project_id = :projectId
                """)
                .param("projectId", projectId)
                .query((rs, row) -> {
                    Resource artifact = typed(model, rs.getString("uri"), "Artifact");
                    artifact.addLiteral(label(), rs.getString("filename"));
                    artifact.addLiteral(property("status"), rs.getString("status"));
                    artifact.addProperty(property("belongsToProject"), project);
                    return artifact;
                }).list();

        Map<String, String> termUris = termUris();
        jdbc.sql("""
                select candidate.uri, candidate.title, candidate.status, candidate.confidence,
                       candidate.requirements::text as requirements, artifact.uri as artifact_uri
                from task_candidates candidate
                join artifacts artifact on artifact.id = candidate.artifact_id
                where artifact.project_id = :projectId
                """)
                .param("projectId", projectId)
                .query((rs, row) -> {
                    Resource candidate = typed(model, rs.getString("uri"), "TaskCandidate");
                    candidate.addLiteral(label(), rs.getString("title"));
                    candidate.addLiteral(workspaceId(), properties.workspaceId());
                    candidate.addLiteral(property("status"), rs.getString("status"));
                    candidate.addLiteral(property("confidence"), model.createTypedLiteral(
                            rs.getBigDecimal("confidence"), XSDDatatype.XSDdecimal
                    ));
                    candidate.addProperty(property("derivedFrom"), model.createResource(rs.getString("artifact_uri")));
                    addRequirements(model, candidate, rs.getString("requirements"), termUris);
                    return candidate;
                }).list();

        jdbc.sql("""
                select task.uri, task.title, task.status, task.requirements::text as requirements,
                       candidate.uri as candidate_uri
                from tasks task
                join task_candidates candidate on candidate.id = task.candidate_id
                where task.project_id = :projectId
                """)
                .param("projectId", projectId)
                .query((rs, row) -> {
                    Resource task = typed(model, rs.getString("uri"), "Task");
                    task.addLiteral(label(), rs.getString("title"));
                    task.addLiteral(workspaceId(), properties.workspaceId());
                    task.addLiteral(property("status"), rs.getString("status"));
                    task.addProperty(property("belongsToProject"), project);
                    task.addProperty(property("confirmedFrom"), model.createResource(rs.getString("candidate_uri")));
                    addRequirements(model, task, rs.getString("requirements"), termUris);
                    return task;
                }).list();

        jdbc.sql("""
                select membership.uri, membership.role, person.uri as person_uri,
                       person.name, person.title, person.daily_capacity
                from project_memberships membership
                join people person on person.id = membership.person_id
                where membership.project_id = :projectId and membership.status = 'ACTIVE'
                """)
                .param("projectId", projectId)
                .query((rs, row) -> {
                    Resource person = typed(model, rs.getString("person_uri"), "Person");
                    person.addLiteral(label(), rs.getString("name"));
                    person.addLiteral(property("dailyCapacity"), model.createTypedLiteral(
                            rs.getBigDecimal("daily_capacity"), XSDDatatype.XSDdecimal
                    ));
                    Resource membership = typed(model, rs.getString("uri"), "ProjectMembership");
                    membership.addLiteral(property("role"), rs.getString("role"));
                    membership.addProperty(property("belongsToProject"), project);
                    membership.addProperty(property("assignedTo"), person);
                    project.addProperty(property("hasMember"), person);
                    return membership;
                }).list();

        jdbc.sql("""
                select plan.uri as plan_uri, plan.status as plan_status,
                       block.uri as block_uri, block.block_date, block.hours, block.status as block_status,
                       person.uri as person_uri, task.uri as task_uri
                from schedule_plans plan
                left join time_blocks block on block.plan_id = plan.id
                left join people person on person.id = block.person_id
                left join tasks task on task.id = block.task_id
                where plan.project_id = :projectId
                """)
                .param("projectId", projectId)
                .query((rs, row) -> {
                    Resource plan = typed(model, rs.getString("plan_uri"), "SchedulePlan");
                    plan.addLiteral(property("status"), rs.getString("plan_status"));
                    plan.addProperty(property("belongsToProject"), project);
                    String blockUri = rs.getString("block_uri");
                    if (blockUri != null) {
                        Resource block = typed(model, blockUri, "TimeBlock");
                        block.addLiteral(property("status"), rs.getString("block_status"));
                        block.addLiteral(property("hours"), model.createTypedLiteral(
                                rs.getBigDecimal("hours"), XSDDatatype.XSDdecimal
                        ));
                        block.addLiteral(property("blockDate"), model.createTypedLiteral(
                                rs.getDate("block_date").toLocalDate().toString(), XSDDatatype.XSDdate
                        ));
                        block.addProperty(property("assignedTo"), model.createResource(rs.getString("person_uri")));
                        block.addProperty(property("scheduledTask"), model.createResource(rs.getString("task_uri")));
                        plan.addProperty(property("containsTimeBlock"), block);
                    }
                    return plan;
                }).list();
        return model;
    }

    public VocabularyProjection buildVocabulary() {
        Model model = model();
        jdbc.sql("""
                select uri, code, label, definition, semantic_revision
                from capability_term_cache
                where workspace_id = :workspaceId and status = 'ACTIVE'
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    addCapability(
                            model,
                            rs.getString("uri"),
                            rs.getString("code"),
                            rs.getString("label"),
                            rs.getString("definition"),
                            rs.getLong("semantic_revision")
                    );
                    return 1;
                }).list();

        jdbc.sql("""
                select uri, name, daily_capacity from people
                where workspace_id = :workspaceId and active = true
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    Resource person = typed(model, rs.getString("uri"), "Person");
                    person.addLiteral(label(), rs.getString("name"));
                    person.addLiteral(workspaceId(), properties.workspaceId());
                    person.addLiteral(property("dailyCapacity"), model.createTypedLiteral(
                            rs.getBigDecimal("daily_capacity"), XSDDatatype.XSDdecimal
                    ));
                    return person;
                }).list();

        jdbc.sql("""
                select claim.uri, claim.level, claim.revision, person.uri as person_uri,
                       claim.capability_uri
                from person_capability_claims claim
                join people person on person.id = claim.person_id
                where claim.workspace_id = :workspaceId and claim.status = 'CONFIRMED'
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    Resource person = model.createResource(rs.getString("person_uri"));
                    Resource claim = typed(model, rs.getString("uri"), "CapabilityClaim");
                    claim.addProperty(property("claimedBy"), person);
                    claim.addProperty(property("assertsCapability"), model.createResource(rs.getString("capability_uri")));
                    claim.addLiteral(property("level"), rs.getInt("level"));
                    claim.addLiteral(property("revision"), rs.getInt("revision"));
                    person.addProperty(property("hasCapabilityClaim"), claim);
                    return claim;
                }).list();

        List<CapabilityPublication> publications = jdbc.sql("""
                select id, published_capability_uri, proposed_code, proposed_label, definition
                from capability_term_proposals
                where workspace_id = :workspaceId
                  and status in ('APPROVED_PENDING_PUBLICATION', 'PUBLICATION_FAILED')
                order by submitted_at
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new CapabilityPublication(
                        rs.getObject("id", UUID.class),
                        rs.getString("published_capability_uri"),
                        rs.getString("proposed_code"),
                        rs.getString("proposed_label"),
                        rs.getString("definition")
                ))
                .list();
        long semanticRevision = System.currentTimeMillis();
        publications.forEach(proposal -> addCapability(
                model,
                proposal.capabilityUri(),
                proposal.code(),
                proposal.label(),
                proposal.definition(),
                semanticRevision
        ));
        return new VocabularyProjection(model, publications, semanticRevision);
    }

    private void addRequirements(
            Model model,
            Resource owner,
            String jsonValue,
            Map<String, String> termUris
    ) {
        List<Map<String, Object>> requirements = json.read(
                jsonValue,
                new TypeReference<List<Map<String, Object>>>() {
                }
        );
        int index = 0;
        for (Map<String, Object> requirement : requirements) {
            String code = String.valueOf(requirement.get("code"));
            String capabilityUri = termUris.getOrDefault(
                    code,
                    "urn:rdf-platform:workspace:" + properties.workspaceId() + ":capability:" + code
            );
            Resource capability = typed(model, capabilityUri, "Capability");
            capability.addLiteral(workspaceId(), properties.workspaceId());
            capability.addLiteral(property("code"), code);
            capability.addLiteral(label(), String.valueOf(requirement.getOrDefault("label", code)));
            String requirementUri = owner.getURI() + ":requirement:" + index++;
            Resource node = typed(model, requirementUri, "CapabilityRequirement");
            node.addProperty(property("assertsCapability"), capability);
            Object level = requirement.get("minLevel");
            if (level instanceof Number number) {
                node.addLiteral(property("level"), number.intValue());
            }
            owner.addProperty(property("requiresCapability"), node);
        }
    }

    private Map<String, String> termUris() {
        Map<String, String> result = new HashMap<>();
        jdbc.sql("""
                select code, uri from capability_term_cache
                where workspace_id = :workspaceId and status = 'ACTIVE'
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> result.put(rs.getString("code"), rs.getString("uri")))
                .list();
        return result;
    }

    private void addCapability(
            Model model,
            String uri,
            String code,
            String labelValue,
            String definition,
            long revision
    ) {
        Resource term = typed(model, uri, "Capability");
        term.addLiteral(workspaceId(), properties.workspaceId());
        term.addLiteral(property("code"), code);
        term.addLiteral(label(), model.createLiteral(labelValue, "zh"));
        term.addLiteral(RDFS.comment, definition == null ? "" : definition);
        term.addLiteral(property("revision"), revision);
    }

    private Model model() {
        Model model = ModelFactory.createDefaultModel();
        model.setNsPrefix("fde", FDE);
        model.setNsPrefix("rdf", RDF.getURI());
        model.setNsPrefix("rdfs", RDFS.getURI());
        return model;
    }

    private Resource typed(Model model, String uri, String type) {
        return model.createResource(uri).addProperty(RDF.type, model.createResource(FDE + type));
    }

    private Property property(String local) {
        return ResourceFactory.createProperty(FDE, local);
    }

    private Property label() {
        return property("label");
    }

    private Property workspaceId() {
        return property("workspaceId");
    }

    public record VocabularyProjection(
            Model model,
            List<CapabilityPublication> publications,
            long semanticRevision
    ) {
    }

    public record CapabilityPublication(
            UUID id,
            String capabilityUri,
            String code,
            String label,
            String definition
    ) {
    }
}
