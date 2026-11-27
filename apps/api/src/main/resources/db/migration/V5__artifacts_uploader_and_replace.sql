alter table artifacts
    add column if not exists created_by uuid references people(id);
