-- Preserve existing rows as revocation history. First keep each account's highest role.
with ranked as (
    select ur.id, row_number() over (partition by ur.user_id order by
        case r.code when 'ADVISOR' then 6 when 'PRESIDENT' then 5 when 'VICE_PRESIDENT' then 4
            when 'MINISTER' then 3 when 'VICE_MINISTER' then 2 else 1 end desc,
        ur.granted_at, ur.id) as position
    from user_organization_roles ur join organization_roles r on r.id=ur.role_id
    where ur.revoked_at is null
)
update user_organization_roles set revoked_at=now()
where id in (select id from ranked where position>1);

-- In a legacy database with duplicate officeholders prefer an available account, then the oldest appointment.
with ranked as (
    select ur.id, row_number() over (partition by ur.role_id order by (u.status='NORMAL') desc,
        coalesce(m.status='ACTIVE',false) desc, ur.granted_at, ur.id) as position
    from user_organization_roles ur join organization_roles r on r.id=ur.role_id join users u on u.id=ur.user_id
    left join memberships m on m.user_id=u.id
    where ur.revoked_at is null and r.code in ('PRESIDENT','ADVISOR')
), displaced as (
    update user_organization_roles ur set revoked_at=now()
    where ur.id in (select id from ranked where position>1)
    returning ur.user_id
)
insert into user_organization_roles(id,user_id,role_id,granted_at)
select gen_random_uuid(),d.user_id,r.id,now() from displaced d cross join organization_roles r where r.code='VICE_PRESIDENT'
on conflict (user_id,role_id) do update set revoked_at=null,revoked_by=null,granted_at=excluded.granted_at,granted_by=null;

insert into user_organization_roles(id,user_id,role_id,granted_at)
select gen_random_uuid(),m.user_id,r.id,now() from memberships m cross join organization_roles r
where m.status='ACTIVE' and r.code='MEMBER'
  and not exists (select 1 from user_organization_roles ur where ur.user_id=m.user_id and ur.revoked_at is null)
on conflict (user_id,role_id) do update set revoked_at=null,revoked_by=null,granted_at=excluded.granted_at,granted_by=null;

create unique index uq_one_active_organization_role on user_organization_roles(user_id) where revoked_at is null;
-- These IDs are stable role definitions inserted by V3.
create unique index uq_one_officeholder_per_top_role on user_organization_roles(role_id)
where revoked_at is null and role_id in ('00000000-0000-0000-0000-000000000005', '00000000-0000-0000-0000-000000000006');
