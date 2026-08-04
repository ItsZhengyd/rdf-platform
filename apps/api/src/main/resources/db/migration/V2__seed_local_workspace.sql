insert into projects (id, workspace_id, uri, name, description, deadline, status)
values (
    '00000000-0000-0000-0000-000000000001',
    'default',
    'urn:rdf-platform:workspace:default:project:00000000-0000-0000-0000-000000000001',
    'FDE 纵向闭环示例项目',
    '用于验证材料识别、能力推荐、排程审批和个人执行的示例项目。',
    current_date + 30,
    'ACTIVE'
);

insert into people (id, workspace_id, uri, name, title, daily_capacity, capabilities, role_bindings)
values
(
    '00000000-0000-0000-0000-000000000101',
    'default',
    'urn:rdf-platform:workspace:default:person:00000000-0000-0000-0000-000000000101',
    '周明',
    '技术经理',
    6,
    '[{"code":"requirement-analysis","label":"需求分析","level":4,"confirmed":true},{"code":"solution-design","label":"方案设计","level":5,"confirmed":true},{"code":"java","label":"Java","level":4,"confirmed":true},{"code":"technical-writing","label":"技术写作","level":4,"confirmed":true}]',
    '[{"role":"PROJECT_MANAGER","scopeType":"PROJECT","scopeId":"00000000-0000-0000-0000-000000000001"},{"role":"RESOURCE_APPROVER","scopeType":"WORKSPACE","scopeId":"default"}]'
),
(
    '00000000-0000-0000-0000-000000000102',
    'default',
    'urn:rdf-platform:workspace:default:person:00000000-0000-0000-0000-000000000102',
    '林悦',
    '开发工程师',
    6,
    '[{"code":"requirement-analysis","label":"需求分析","level":4,"confirmed":true},{"code":"solution-design","label":"方案设计","level":3,"confirmed":true},{"code":"react","label":"React","level":5,"confirmed":true},{"code":"technical-writing","label":"技术写作","level":4,"confirmed":true}]',
    '[{"role":"PROJECT_MEMBER","scopeType":"PROJECT","scopeId":"00000000-0000-0000-0000-000000000001"}]'
),
(
    '00000000-0000-0000-0000-000000000103',
    'default',
    'urn:rdf-platform:workspace:default:person:00000000-0000-0000-0000-000000000103',
    '陈航',
    '全栈工程师',
    6,
    '[{"code":"java","label":"Java","level":5,"confirmed":true},{"code":"react","label":"React","level":4,"confirmed":true},{"code":"testing","label":"测试","level":4,"confirmed":true},{"code":"deployment","label":"部署","level":3,"confirmed":true}]',
    '[{"role":"PROJECT_MEMBER","scopeType":"PROJECT","scopeId":"00000000-0000-0000-0000-000000000001"}]'
);
