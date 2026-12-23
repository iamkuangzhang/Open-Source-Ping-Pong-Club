package org.opensourcepingpong.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.opensourcepingpong.auth.AuthService;
import org.opensourcepingpong.auth.JwtService;
import org.opensourcepingpong.user.UserService;
import org.opensourcepingpong.membership.MembershipService;
import org.opensourcepingpong.membership.MemberQrService;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.OrganizationService;
import org.opensourcepingpong.organization.OrgDirectoryService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.opensourcepingpong.competition.ScheduleService;
import org.opensourcepingpong.competition.GroupStandingsService;
import org.opensourcepingpong.competition.ExamResultExport;
import org.opensourcepingpong.rating.RatingSettlementService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest
@Import(SecurityConfiguration.class)
class SecurityConfigurationTest {
    @MockBean JwtService jwtService;
    @MockBean org.opensourcepingpong.user.domain.UserRepository users;
    @MockBean AuthService authService;
    @MockBean org.opensourcepingpong.auth.ContactIdentityService contactIdentityService;
    @MockBean UserService userService;
    @MockBean MembershipService membershipService;
    @MockBean MemberQrService memberQrService;
    @MockBean AuthorizationService authorizationService;
    @MockBean OrganizationService organizationService;
    @MockBean OrgDirectoryService orgDirectoryService;
    @MockBean JdbcTemplate jdbcTemplate;
    @MockBean ScheduleService scheduleService;
    @MockBean GroupStandingsService groupStandingsService;
    @MockBean ExamResultExport examResultExport;
    @MockBean RatingSettlementService ratingSettlementService;
    @Autowired MockMvc mockMvc;

    @Test
    void apiRequiresAuthenticationWithStandardResponse() throws Exception {
        mockMvc.perform(get("/api/v1/example").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("AUTH_TOKEN_EXPIRED"));
    }

    @Test
    void newManagementReadsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/admin/members")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/organization/roles")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/organizations")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/membership/me/access")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/me/activity/posts")).andExpect(status().isUnauthorized());
    }
}
