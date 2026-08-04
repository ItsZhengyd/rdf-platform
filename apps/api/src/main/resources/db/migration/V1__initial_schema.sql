create table projects (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    name varchar(200) not null,
    description text not null default '',
    deadline date,
    status varchar(32) not null,
    created_at timestamptz not null default now()
);

create table artifacts (
    id uuid primary key,
    project_id uuid not null references projects(id),
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    filename varchar(255) not null,
    content_type varchar(120) not null,
    sha256 char(64) not null,
    storage_path text not null,
    extracted_text text,
    status varchar(32) not null,
    error_message text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (workspace_id, sha256)
);

create table task_candidates (
    id uuid primary key,
    artifact_id uuid not null references artifacts(id),
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    status varchar(32) not null,
    title varchar(240) not null,
    description text not null,
    deliverable text not null,
    acceptance_criteria text not null,
    effort_hours numeric(8,2) not null check (effort_hours > 0),
    priority varchar(20) not null,
    confidence numeric(5,4) not null check (confidence between 0 and 1),
    evidence_locator varchar(200) not null,
    evidence_excerpt varchar(1200) not null,
    extractor_version varchar(80) not null,
    model_id varchar(120) not null,
    prompt_version varchar(80) not null,
    requirements jsonb not null,
    version integer not null default 0,
    reviewed_by uuid,
    reviewed_at timestamptz,
    created_at timestamptz not null default now()
);

create table tasks (
    id uuid primary key,
    project_id uuid not null references projects(id),
    candidate_id uuid not null unique references task_candidates(id),
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    title varchar(240) not null,
    description text not null,
    deliverable text not null,
    acceptance_criteria text not null,
    effort_hours numeric(8,2) not null,
    priority varchar(20) not null,
    status varchar(32) not null,
    requirements jsonb not null,
    created_at timestamptz not null default now()
);

create table people (
    id uuid primary key,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    name varchar(120) not null,
    title varchar(120) not null,
    active boolean not null default true,
    daily_capacity numeric(5,2) not null check (daily_capacity >= 0),
    capabilities jsonb not null,
    role_bindings jsonb not null,
    created_at timestamptz not null default now()
);

create table schedule_plans (
    id uuid primary key,
    project_id uuid not null references projects(id),
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    status varchar(32) not null,
    expected_finish date,
    objective_score numeric(12,2) not null,
    score_breakdown jsonb not null,
    explanation text not null,
    semantic_revision bigint not null default 1,
    submitted_by uuid,
    submitted_at timestamptz,
    approved_by uuid,
    approved_at timestamptz,
    created_at timestamptz not null default now()
);

create table time_blocks (
    id uuid primary key,
    plan_id uuid not null references schedule_plans(id) on delete cascade,
    workspace_id varchar(80) not null,
    uri varchar(255) not null unique,
    person_id uuid not null references people(id),
    task_id uuid not null references tasks(id),
    block_date date not null,
    hours numeric(5,2) not null check (hours > 0),
    status varchar(32) not null,
    actual_hours numeric(5,2),
    created_at timestamptz not null default now()
);

create table audit_events (
    id uuid primary key,
    workspace_id varchar(80) not null,
    aggregate_uri varchar(255) not null,
    event_type varchar(120) not null,
    actor_id uuid,
    details jsonb not null,
    created_at timestamptz not null default now()
);

create index idx_artifacts_project on artifacts(project_id, created_at desc);
create index idx_candidates_artifact on task_candidates(artifact_id, created_at);
create index idx_tasks_project on tasks(project_id, created_at);
create index idx_blocks_person_date on time_blocks(person_id, block_date);
create index idx_audit_aggregate on audit_events(aggregate_uri, created_at);
