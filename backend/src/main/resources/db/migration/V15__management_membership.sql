INSERT INTO memberships(id, user_id, member_number, status, joined_at, created_at, updated_at)
SELECT gen_random_uuid(), u.id,
       'OSC-' || upper(substr(md5(u.id::text || random()::text), 1, 8)),
       'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM users u
WHERE EXISTS (
  SELECT 1 FROM user_organization_roles ur
  JOIN organization_roles r ON r.id = ur.role_id
  WHERE ur.user_id = u.id
    AND ur.revoked_at IS NULL
    AND r.code IN ('VICE_MINISTER', 'MINISTER', 'VICE_PRESIDENT', 'PRESIDENT', 'ADVISOR')
)
AND NOT EXISTS (SELECT 1 FROM memberships m WHERE m.user_id = u.id);

INSERT INTO user_organization_roles(id, user_id, role_id, granted_at)
SELECT gen_random_uuid(), m.user_id, r.id, CURRENT_TIMESTAMP
FROM memberships m
JOIN organization_roles r ON r.code = 'MEMBER'
WHERE NOT EXISTS (
  SELECT 1 FROM user_organization_roles ur
  WHERE ur.user_id = m.user_id AND ur.role_id = r.id AND ur.revoked_at IS NULL
);

INSERT INTO rating_accounts(user_id, current_rating, highest_rating, rated_matches, wins, losses, version)
SELECT m.user_id, 1400, 1400, 0, 0, 0, 0
FROM memberships m
WHERE NOT EXISTS (SELECT 1 FROM rating_accounts ra WHERE ra.user_id = m.user_id);

INSERT INTO rating_ledger(id, user_id, source_type, source_id, rating_before, rating_delta, rating_after, result, rule_version, reason)
SELECT gen_random_uuid(), ra.user_id, 'INITIAL', ra.user_id, 1400, 0, 1400, NULL, 'V1', '管理员初始成员积分'
FROM rating_accounts ra
WHERE NOT EXISTS (
  SELECT 1 FROM rating_ledger rl WHERE rl.user_id = ra.user_id AND rl.source_type = 'INITIAL'
);
