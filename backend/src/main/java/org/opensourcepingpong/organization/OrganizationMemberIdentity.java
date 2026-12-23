package org.opensourcepingpong.organization;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public record OrganizationMemberIdentity(String role, String memberNumber, String verifiedName,
        String nickname, String organizationName, String joinedAt) {
    public static OrganizationMemberIdentity find(JdbcTemplate jdbc, UUID organization, UUID user) {
        return jdbc.query("""
            select m.role,extract(epoch from m.joined_at)::text joined_at,p.nickname,o.name organization_name,
                (select r.real_name from org_join_requests r where r.organization_id=o.id
                  and r.user_id=m.user_id and r.status='APPROVED' order by r.reviewed_at desc,r.id limit 1) verified_name
            from org_memberships m join organizations o on o.id=m.organization_id
            join users u on u.id=m.user_id join user_profiles p on p.user_id=u.id
            where m.organization_id=? and m.user_id=? and m.left_at is null and u.status='NORMAL'
            """, (rs,i) -> new OrganizationMemberIdentity(rs.getString("role"),
                "OSC-"+user.toString().replace("-","").substring(0,12).toUpperCase(java.util.Locale.ROOT),
                rs.getString("verified_name"),rs.getString("nickname"),rs.getString("organization_name"),
                rs.getString("joined_at")),organization,user).stream().findFirst().orElse(null);
    }
}
