ALTER TABLE org_join_requests DROP CONSTRAINT org_join_requests_status_check;
ALTER TABLE org_join_requests ADD CONSTRAINT org_join_requests_status_check
    CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED'));

ALTER TABLE organizations
    ADD COLUMN creation_request_user_id uuid REFERENCES users(id),
    ADD COLUMN creation_request_key varchar(80),
    ADD CONSTRAINT uq_org_creation_request UNIQUE (creation_request_user_id, creation_request_key),
    ADD CONSTRAINT chk_org_creation_request_pair
        CHECK ((creation_request_user_id IS NULL) = (creation_request_key IS NULL));
