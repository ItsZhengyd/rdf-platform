create unique index uq_capability_proposal_open_code
    on capability_term_proposals(workspace_id, proposed_code)
    where status in (
        'PENDING_REVIEW',
        'APPROVED_PENDING_PUBLICATION',
        'PUBLICATION_FAILED'
    );

alter table projects add constraint uq_projects_workspace_id unique (workspace_id, id);
alter table people add constraint uq_people_workspace_id unique (workspace_id, id);
alter table capability_term_cache
    add constraint uq_capability_terms_workspace_uri unique (workspace_id, uri);

alter table project_memberships
    add constraint fk_membership_project_workspace
        foreign key (workspace_id, project_id) references projects(workspace_id, id),
    add constraint fk_membership_person_workspace
        foreign key (workspace_id, person_id) references people(workspace_id, id);

alter table workspace_role_assignments
    add constraint fk_workspace_role_person
        foreign key (workspace_id, person_id) references people(workspace_id, id);

alter table person_capability_claims
    add constraint fk_claim_person_workspace
        foreign key (workspace_id, person_id) references people(workspace_id, id),
    add constraint fk_claim_submitter_workspace
        foreign key (workspace_id, submitted_by) references people(workspace_id, id),
    add constraint fk_claim_reviewer_workspace
        foreign key (workspace_id, reviewed_by) references people(workspace_id, id),
    add constraint fk_claim_term_workspace
        foreign key (workspace_id, capability_uri)
            references capability_term_cache(workspace_id, uri);

alter table profile_change_requests
    add constraint fk_profile_person_workspace
        foreign key (workspace_id, person_id) references people(workspace_id, id),
    add constraint fk_profile_submitter_workspace
        foreign key (workspace_id, submitted_by) references people(workspace_id, id),
    add constraint fk_profile_reviewer_workspace
        foreign key (workspace_id, reviewed_by) references people(workspace_id, id);

alter table capability_term_proposals
    add constraint fk_proposal_submitter_workspace
        foreign key (workspace_id, submitted_by) references people(workspace_id, id),
    add constraint fk_proposal_reviewer_workspace
        foreign key (workspace_id, reviewed_by) references people(workspace_id, id);

alter table outbox_events
    add constraint fk_outbox_project_workspace
        foreign key (workspace_id, project_id) references projects(workspace_id, id);

alter table semantic_projection_state
    add constraint fk_projection_project_workspace
        foreign key (workspace_id, project_id) references projects(workspace_id, id);
