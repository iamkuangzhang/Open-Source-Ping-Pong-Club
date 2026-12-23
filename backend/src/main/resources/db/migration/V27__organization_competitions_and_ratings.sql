-- All existing business data belongs to the legacy organization. Retain all identifiers.
alter table competitions add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);
create index idx_competitions_org_status on competitions(organization_id,status);

alter table rating_accounts add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);
alter table rating_accounts drop constraint rating_accounts_pkey;
alter table rating_accounts add primary key (organization_id,user_id);
create index idx_rating_accounts_org_ranking on rating_accounts(organization_id,current_rating desc,rated_matches desc);

alter table rating_ledger add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);
create index idx_rating_ledger_org_user on rating_ledger(organization_id,user_id,created_at desc);

alter table notifications add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);
create index idx_notifications_org_user on notifications(organization_id,user_id,created_at desc);

create view competition_active_members as
    select o.id organization_id,m.user_id
        from memberships m cross join organizations o where o.legacy and m.status='ACTIVE'
    union all
    select m.organization_id,m.user_id from org_memberships m join organizations o on o.id=m.organization_id
        where not o.legacy and m.left_at is null;

-- Existing members of new organizations receive exactly one opening balance.
with initialized as (
    insert into rating_accounts(organization_id,user_id)
    select m.organization_id,m.user_id from org_memberships m join organizations o on o.id=m.organization_id
    where not o.legacy and m.left_at is null
    on conflict (organization_id,user_id) do nothing returning organization_id,user_id
)
insert into rating_ledger(id,organization_id,user_id,source_type,rating_delta,rating_after,rule_version)
select gen_random_uuid(),organization_id,user_id,'INITIAL',1400,1400,'V1' from initialized;
