create table organizations (
    id uuid primary key,
    name varchar(80) not null check (length(btrim(name)) >= 2),
    kind varchar(20) not null check (kind in ('SCHOOL','COMPANY','CLUB','OTHER')),
    region varchar(80) not null default '',
    description varchar(500) not null default '',
    legacy boolean not null default false,
    created_at timestamptz not null default now()
);
create unique index uq_organizations_legacy on organizations(legacy) where legacy;
insert into organizations(id,name,kind,description,legacy)
values ('d135e4b4-0a80-46d1-84e9-3db2a2d14501','开源乓协','CLUB','开源乓协原有的乒乓球组织。',true);

create table org_memberships (
    organization_id uuid not null references organizations(id),
    user_id uuid not null references users(id),
    role varchar(12) not null check (role in ('PRESIDENT','ADMIN','MEMBER')),
    joined_at timestamptz not null default now(),
    left_at timestamptz,
    primary key (organization_id,user_id),
    check (left_at is null or role='MEMBER')
);
create unique index uq_org_president on org_memberships(organization_id) where role='PRESIDENT' and left_at is null;
create index idx_org_memberships_user on org_memberships(user_id) where left_at is null;

create table org_join_requests (
    id uuid primary key,
    organization_id uuid not null references organizations(id),
    user_id uuid not null references users(id),
    reason varchar(500) not null default '',
    status varchar(12) not null check (status in ('PENDING','APPROVED','REJECTED')),
    created_at timestamptz not null default now(),
    reviewer_user_id uuid references users(id),
    reviewed_at timestamptz
);
create unique index uq_org_request_pending on org_join_requests(organization_id,user_id) where status='PENDING';
create index idx_org_requests_org_status on org_join_requests(organization_id,status,created_at);
create index idx_org_requests_user on org_join_requests(user_id,organization_id,created_at desc);

create table org_presidency_transfers (
    organization_id uuid primary key references organizations(id),
    from_user_id uuid not null,
    to_user_id uuid not null,
    check (from_user_id <> to_user_id),
    foreign key (organization_id,from_user_id) references org_memberships(organization_id,user_id),
    foreign key (organization_id,to_user_id) references org_memberships(organization_id,user_id)
);

create table org_audit_events (
    id uuid primary key,
    organization_id uuid not null references organizations(id),
    actor_user_id uuid not null references users(id),
    operation varchar(40) not null,
    target_user_id uuid references users(id),
    created_at timestamptz not null default now()
);
