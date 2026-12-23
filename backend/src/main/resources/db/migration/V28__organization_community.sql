alter table community_posts add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);
alter table forum_posts add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);
alter table market_images add column organization_id uuid not null
    default 'd135e4b4-0a80-46d1-84e9-3db2a2d14501' references organizations(id);

create index idx_community_org_type_recent on community_posts(organization_id,post_type,created_at desc);
create index idx_forum_org_status_recent on forum_posts(organization_id,status,created_at desc);
create index idx_market_images_org_owner on market_images(organization_id,owner_user_id);
-- Existing attachments and posts retain their legacy association. Enforce it for future writes.
alter table market_images add constraint uq_market_image_org unique (organization_id,id);
alter table community_posts add constraint fk_community_market_image_org
    foreign key (organization_id,market_image_id) references market_images(organization_id,id);
