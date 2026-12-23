package org.opensourcepingpong.organization;

import java.util.UUID;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.RequestAttributes;

/** Scope established only by the authenticated MVC entry gate. */
public record OrganizationScope(UUID id, boolean legacy, String role) {
    public static final UUID LEGACY_ID = UUID.fromString("d135e4b4-0a80-46d1-84e9-3db2a2d14501");
    static final String ATTRIBUTE = OrganizationScope.class.getName();
    private static final OrganizationScope LEGACY = new OrganizationScope(LEGACY_ID, true, null);

    public static OrganizationScope current() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        return request != null && request.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof OrganizationScope scope
            ? scope : LEGACY;
    }

    public boolean managesCompetitions() { return "PRESIDENT".equals(role) || "ADMIN".equals(role); }
}
