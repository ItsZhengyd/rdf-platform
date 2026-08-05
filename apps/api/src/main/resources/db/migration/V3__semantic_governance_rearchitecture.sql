create table project_memberships (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    project_id uuid not null references projects(id) on delete cascade,
    person_id uuid not null references people(id) on delete cascade,
    role varchar(40) not null,
    status varchar(24) not null default 'ACTIVE',
    version integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (project_id, person_id, role)
);

create table workspace_role_assignments (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    person_id uuid not null references people(id) on delete cascade,
    role varchar(40) not null,
    version integer not null default 0,
    created_at timestamptz not null default now(),
    unique (workspace_id, person_id, role)
);

create table capability_term_cache (
    uri varchar(255) primary key,
    workspace_id varchar(80) not null,
    code varchar(120) not null,
    label varchar(160) not null,
    definition text not null default '',
    aliases jsonb not null default '[]',
    status varchar(24) not null default 'ACTIVE',
    semantic_revision bigint not null default 1,
    updated_at timestamptz not null default now(),
    unique (workspace_id, code)
);

create table capability_term_proposals (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    proposed_code varchar(120) not null,
    proposed_label varchar(160) not null,
    definition text not null default '',
    status varchar(40) not null,
    submitted_by uuid not null references people(id),
    submitted_at timestamptz not null default now(),
    reviewed_by uuid references people(id),
    reviewed_at timestamptz,
    review_comment text,
    published_capability_uri varchar(255),
    publication_error text,
    version integer not null default 0
);

create table person_capability_claims (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    person_id uuid not null references people(id) on delete cascade,
    capability_uri varchar(255) not null references capability_term_cache(uri),
    level integer not null check (level between 1 and 5),
    status varchar(24) not null,
    revision integer not null,
    supersedes_claim_id uuid references person_capability_claims(id),
    submitted_by uuid not null references people(id),
    submitted_at timestamptz not null default now(),
    submission_reason text not null default '',
    reviewed_by uuid references people(id),
    reviewed_at timestamptz,
    review_comment text,
    version integer not null default 0,
    unique (person_id, capability_uri, revision)
);

create unique index uq_person_capability_confirmed
    on person_capability_claims(person_id, capability_uri)
    where status = 'CONFIRMED';

create unique index uq_person_capability_pending
    on person_capability_claims(person_id, capability_uri)
    where status = 'PENDING_REVIEW';

create table profile_change_requests (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    person_id uuid not null references people(id) on delete cascade,
    field_name varchar(80) not null,
    previous_value varchar(255) not null,
    proposed_value varchar(255) not null,
    status varchar(24) not null,
    submitted_by uuid not null references people(id),
    submitted_at timestamptz not null default now(),
    submission_reason text not null default '',
    reviewed_by uuid references people(id),
    reviewed_at timestamptz,
    review_comment text,
    version integer not null default 0
);

create unique index uq_profile_change_pending
    on profile_change_requests(person_id, field_name)
    where status = 'PENDING_REVIEW';

create table outbox_events (
    id uuid primary key,
    workspace_id varchar(80) not null,
    aggregate_uri varchar(255) not null,
    aggregate_version bigint not null,
    event_type varchar(120) not null,
    project_id uuid references projects(id) on delete cascade,
    payload jsonb not null default '{}',
    status varchar(24) not null default 'PENDING',
    attempts integer not null default 0,
    occurred_at timestamptz not null default now(),
    next_attempt_at timestamptz not null default now(),
    projected_at timestamptz,
    last_error text
);

create index idx_outbox_pending
    on outbox_events(status, next_attempt_at, occurred_at);

create table semantic_projection_state (
    scope_uri varchar(255) primary key,
    workspace_id varchar(80) not null,
    project_id uuid references projects(id) on delete cascade,
    semantic_revision bigint not null default 0,
    status varchar(24) not null default 'PENDING',
    last_projected_at timestamptz,
    last_error text,
    updated_at timestamptz not null default now()
);

insert into capability_term_cache(uri, workspace_id, code, label)
values
    ('urn:rdf-platform:workspace:default:capability:requirement-analysis', 'default', 'requirement-analysis', '需求分析'),
    ('urn:rdf-platform:workspace:default:capability:solution-design', 'default', 'solution-design', '方案设计'),
    ('urn:rdf-platform:workspace:default:capability:task-decomposition', 'default', 'task-decomposition', '任务拆解'),
    ('urn:rdf-platform:workspace:default:capability:java', 'default', 'java', 'Java'),
    ('urn:rdf-platform:workspace:default:capability:react', 'default', 'react', 'React'),
    ('urn:rdf-platform:workspace:default:capability:testing', 'default', 'testing', '测试'),
    ('urn:rdf-platform:workspace:default:capability:deployment', 'default', 'deployment', '部署'),
    ('urn:rdf-platform:workspace:default:capability:technical-writing', 'default', 'technical-writing', '技术写作'),
    ('urn:rdf-platform:workspace:default:capability:customer-communication', 'default', 'customer-communication', '客户沟通')
on conflict (workspace_id, code) do nothing;

insert into capability_term_cache(uri, workspace_id, code, label)
select distinct
    'urn:rdf-platform:workspace:' || p.workspace_id || ':capability:' || (capability.value ->> 'code'),
    p.workspace_id,
    capability.value ->> 'code',
    capability.value ->> 'label'
from people p
cross join lateral jsonb_array_elements(p.capabilities) capability(value)
on conflict (workspace_id, code) do update set label = excluded.label;

do $$
begin
    if exists (
        select 1
        from people person
        cross join lateral jsonb_array_elements(person.role_bindings) role(value)
        where coalesce(value ->> 'scopeType', '') not in ('PROJECT', 'WORKSPACE')
           or coalesce(value ->> 'role', '') = ''
           or (
                value ->> 'scopeType' = 'PROJECT'
                and value ->> 'role' not in ('PROJECT_MANAGER', 'PROJECT_MEMBER')
           )
           or (
                value ->> 'scopeType' = 'PROJECT'
                and (
                    coalesce(value ->> 'scopeId', '') !~
                        '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
                    or not exists (
                        select 1 from projects project
                        where project.id::text = value ->> 'scopeId'
                          and project.workspace_id = person.workspace_id
                    )
                )
           )
           or (
                value ->> 'scopeType' = 'WORKSPACE'
                and (
                    value ->> 'role' <> 'RESOURCE_APPROVER'
                    or coalesce(value ->> 'scopeId', '') <> person.workspace_id
                )
           )
    ) then
        raise exception 'Cannot migrate role_bindings: invalid scope, role, project, or workspace';
    end if;
end $$;

with role_data as (
    select p.id as person_id, p.workspace_id, role.value
    from people p
    cross join lateral jsonb_array_elements(p.role_bindings) role(value)
), project_roles as (
    select
        md5(person_id::text || ':' || (value ->> 'scopeId') || ':' || (value ->> 'role'))::uuid as id,
        person_id,
        workspace_id,
        (value ->> 'scopeId')::uuid as project_id,
        value ->> 'role' as role
    from role_data
    where value ->> 'scopeType' = 'PROJECT'
)
insert into project_memberships(id, workspace_id, uri, project_id, person_id, role)
select
    id,
    workspace_id,
    'urn:rdf-platform:workspace:' || workspace_id || ':project-membership:' || id,
    project_id,
    person_id,
    role
from project_roles
on conflict (project_id, person_id, role) do nothing;

with role_data as (
    select p.id as person_id, p.workspace_id, role.value
    from people p
    cross join lateral jsonb_array_elements(p.role_bindings) role(value)
), workspace_roles as (
    select
        md5(person_id::text || ':' || workspace_id || ':' || (value ->> 'role'))::uuid as id,
        person_id,
        workspace_id,
        value ->> 'role' as role
    from role_data
    where value ->> 'scopeType' = 'WORKSPACE'
)
insert into workspace_role_assignments(id, workspace_id, uri, person_id, role)
select
    id,
    workspace_id,
    'urn:rdf-platform:workspace:' || workspace_id || ':workspace-role:' || id,
    person_id,
    role
from workspace_roles
on conflict (workspace_id, person_id, role) do nothing;

with capability_data as (
    select p.id as person_id, p.workspace_id, capability.value
    from people p
    cross join lateral jsonb_array_elements(p.capabilities) capability(value)
), claims as (
    select
        md5(person_id::text || ':' || (value ->> 'code') || ':1')::uuid as id,
        person_id,
        workspace_id,
        'urn:rdf-platform:workspace:' || workspace_id || ':capability:' || (value ->> 'code') as capability_uri,
        (value ->> 'level')::integer as level,
        coalesce((value ->> 'confirmed')::boolean, false) as confirmed
    from capability_data
)
insert into person_capability_claims(
    id, workspace_id, uri, person_id, capability_uri, level, status, revision,
    submitted_by, submission_reason, reviewed_by, reviewed_at, review_comment
)
select
    id,
    workspace_id,
    'urn:rdf-platform:workspace:' || workspace_id || ':capability-claim:' || id,
    person_id,
    capability_uri,
    level,
    case when confirmed then 'CONFIRMED' else 'REJECTED' end,
    1,
    person_id,
    '从 walking skeleton 能力档案迁移',
    case when confirmed then person_id else null end,
    case when confirmed then now() else null end,
    '系统迁移'
from claims;

do $$
declare
    expected_project_roles bigint;
    expected_workspace_roles bigint;
    expected_claims bigint;
begin
    select count(*) into expected_project_roles
    from (
        select distinct person.id, role.value ->> 'scopeId', role.value ->> 'role'
        from people person
        cross join lateral jsonb_array_elements(person.role_bindings) role(value)
        where role.value ->> 'scopeType' = 'PROJECT'
    ) expected;

    select count(*) into expected_workspace_roles
    from (
        select distinct person.id, person.workspace_id, role.value ->> 'role'
        from people person
        cross join lateral jsonb_array_elements(person.role_bindings) role(value)
        where role.value ->> 'scopeType' = 'WORKSPACE'
    ) expected;

    select count(*) into expected_claims
    from (
        select distinct person.id, capability.value ->> 'code'
        from people person
        cross join lateral jsonb_array_elements(person.capabilities) capability(value)
    ) expected;

    if expected_project_roles <> (select count(*) from project_memberships)
       or expected_workspace_roles <> (select count(*) from workspace_role_assignments)
       or expected_claims <> (select count(*) from person_capability_claims) then
        raise exception 'Semantic governance migration reconciliation failed';
    end if;
end $$;

alter table artifacts drop constraint artifacts_workspace_id_sha256_key;
alter table artifacts add constraint uq_artifact_project_hash unique (project_id, sha256);

insert into semantic_projection_state(scope_uri, workspace_id, project_id)
select 'urn:rdf-platform:semantic:project:' || id, workspace_id, id from projects
on conflict (scope_uri) do nothing;

insert into semantic_projection_state(scope_uri, workspace_id)
select 'urn:rdf-platform:semantic:workspace:' || workspace_id || ':vocabulary', workspace_id
from (select distinct workspace_id from people) workspaces
on conflict (scope_uri) do nothing;

insert into outbox_events(id, workspace_id, aggregate_uri, aggregate_version, event_type, project_id)
select
    md5(project.id::text || ':semantic-bootstrap')::uuid,
    project.workspace_id,
    project.uri,
    1,
    'PROJECT_SEMANTIC_REBUILD_REQUESTED',
    project.id
from projects project;

insert into outbox_events(id, workspace_id, aggregate_uri, aggregate_version, event_type)
select
    md5(workspace_id || ':vocabulary-bootstrap')::uuid,
    workspace_id,
    'urn:rdf-platform:workspace:' || workspace_id || ':semantic:vocabulary',
    1,
    'VOCABULARY_SEMANTIC_REBUILD_REQUESTED'
from (select distinct workspace_id from people) workspaces;

alter table people drop column capabilities;
alter table people drop column role_bindings;

create index idx_memberships_person on project_memberships(person_id, project_id);
create index idx_claims_person_status on person_capability_claims(person_id, status);
create index idx_term_cache_search on capability_term_cache(workspace_id, status, label);
