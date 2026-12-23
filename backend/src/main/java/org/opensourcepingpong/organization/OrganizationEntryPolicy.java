package org.opensourcepingpong.organization;

import jakarta.servlet.http.HttpServletRequest;
import org.opensourcepingpong.auth.AuthPrincipal;

public interface OrganizationEntryPolicy {
    void check(HttpServletRequest request, AuthPrincipal user);
}
