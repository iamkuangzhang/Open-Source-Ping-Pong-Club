package org.opensourcepingpong.organization;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class OrganizationEntryConfiguration {
    static final String ORGANIZATION_HEADER = "X-Organization-Id";

    @Bean
    OrganizationEntryPolicy organizationEntryPolicy(JdbcTemplate jdbc) {
        return (request, user) -> {
            if (user == null) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_TOKEN_EXPIRED", "请先登录");
            }
            UUID organization;
            try { organization = UUID.fromString(request.getHeader(ORGANIZATION_HEADER)); }
            catch (IllegalArgumentException | NullPointerException e) { throw forbidden(); }
            var scope = jdbc.query("""
                select o.id,o.legacy,m.role from organizations o
                left join org_memberships m on m.organization_id=o.id and m.user_id=? and m.left_at is null
                where o.id=? and ((not o.legacy and m.role is not null) or (o.legacy and exists (
                    select 1 from memberships l where l.user_id=? and l.status='ACTIVE')))
                """, (rs, i) -> new OrganizationScope(rs.getObject("id",UUID.class),rs.getBoolean("legacy"),rs.getString("role")),
                user.userId(),organization,user.userId()).stream().findFirst().orElseThrow(OrganizationEntryConfiguration::forbidden);
            String pattern = String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
            if (!scope.legacy() && !organizationBusiness(pattern, request)) throw forbidden();
            requireResourceScope(jdbc, request, pattern, scope.id());
            request.setAttribute(OrganizationScope.ATTRIBUTE, scope);
        };
    }

    private static boolean organizationBusiness(String pattern, HttpServletRequest request) {
        return pattern.matches("/api/v1/(?:admin/)?(?:competitions|competition-entries|matches|ratings|notifications|announcements|play-posts|meetups|market-posts|marketplace|forum)(?:/.*)?")
            || "/api/v1/users/me/activity/upcoming-matches".equals(pattern)
            || "/api/v1/users/me/activity/competitions".equals(pattern)
            || ("/api/v1/users/me/activity/{section}".equals(pattern)
                && request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?,?> vars
                && ("play".equals(vars.get("section")) || "posts".equals(vars.get("section"))))
            || "/api/v1/files/images".equals(pattern)
            || "/api/v1/public/market-images/{id}".equals(pattern)
            || "/api/v1/public/avatars/{id}".equals(pattern)
            || "/api/v1/membership/me/qr".equals(pattern)
            || "/api/v1/public/member-verifications/{token}".equals(pattern);
    }

    private static void requireResourceScope(JdbcTemplate jdbc, HttpServletRequest request, String pattern, UUID org) {
        if (!(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?,?> variables)) return;
        String sql, code;
        Object id;
        if (pattern.startsWith("/api/v1/competitions/{id}") || pattern.startsWith("/api/v1/admin/competitions/{id}")) {
            sql = "select 1 from competitions c where c.id=? and c.organization_id=?";
            id = variables.get("id"); code = "COMPETITION_NOT_FOUND";
        } else if (pattern.startsWith("/api/v1/matches/{id}") || pattern.startsWith("/api/v1/admin/matches/{id}")) {
            sql = "select 1 from matches m join competitions c on c.id=m.competition_id where m.id=? and c.organization_id=?";
            id = variables.get("id"); code = "MATCH_NOT_FOUND";
        } else if (pattern.startsWith("/api/v1/admin/competition-entries/{entryId}")) {
            sql = "select 1 from competition_entries e join competitions c on c.id=e.competition_id where e.id=? and c.organization_id=?";
            id = variables.get("entryId"); code = "ENTRY_NOT_FOUND";
        } else return;
        UUID parsed;
        try { parsed = UUID.fromString(String.valueOf(id)); }
        catch (IllegalArgumentException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PARAMETER","无效的赛事资源编号");
        }
        if (jdbc.queryForList(sql,Integer.class,parsed,org).isEmpty())
            throw new BusinessException(HttpStatus.NOT_FOUND,code,"当前组织内没有此资源");
    }

    private static BusinessException forbidden() {
        return new BusinessException(HttpStatus.FORBIDDEN,"ORGANIZATION_ACCESS_REQUIRED","请先进入有权限的组织");
    }

    @Bean
    WebMvcConfigurer organizationEntryGate(OrganizationEntryPolicy policy) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new HandlerInterceptor() {
                    @Override
                    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                        var auth = SecurityContextHolder.getContext().getAuthentication();
                        policy.check(request, auth != null && auth.getPrincipal() instanceof AuthPrincipal p ? p : null);
                        response.setHeader("Cache-Control", "no-store");
                        return true;
                    }
                }).addPathPatterns("/api/v1/**").excludePathPatterns(
                    "/api/v1/auth/**", "/api/v1/organizations", "/api/v1/organizations/**",
                    "/api/v1/users/me", "/api/v1/users/me/with-avatar",
                    "/api/v1/users/me/login-contacts", "/api/v1/users/me/login-contacts/**",
                    "/api/v1/membership/applications", "/api/v1/membership/applications/**",
                    "/api/v1/membership/me/access", "/api/v1/membership/me");
            }
        };
    }
}
