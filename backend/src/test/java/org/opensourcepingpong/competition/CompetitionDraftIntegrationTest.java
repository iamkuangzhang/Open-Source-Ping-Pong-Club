package org.opensourcepingpong.competition;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@org.springframework.context.annotation.Import(org.opensourcepingpong.organization.LegacyContractTestPolicy.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CompetitionDraftIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    @Test void createEditFindAndPublishWithoutLeakingDrafts() throws Exception {
        var manager = authentication(user(true));
        var ordinary = authentication(user(false));
        String title = "草稿回归-" + UUID.randomUUID();
        String draft = json.readTree(mvc.perform(post("/api/v1/admin/competitions").with(manager)
            .contentType(MediaType.APPLICATION_JSON).content(form(title)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data").path("id").asText();
        var managementList = json.readTree(mvc.perform(get("/api/v1/admin/competitions").with(manager))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
        assertTrue(StreamSupport.stream(managementList.spliterator(), false)
            .anyMatch(row -> draft.equals(row.path("id").asText()) && "DRAFT".equals(row.path("status").asText())));
        mvc.perform(get("/api/v1/admin/competitions/{id}", draft).with(manager)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DRAFT"));
        mvc.perform(get("/api/v1/admin/competitions/{id}", draft).with(ordinary)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/competitions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/competitions/{id}", draft)).andExpect(status().isNotFound());
        var publicList = json.readTree(mvc.perform(get("/api/v1/competitions").with(ordinary))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
        assertTrue(StreamSupport.stream(publicList.spliterator(), false).noneMatch(row -> draft.equals(row.path("id").asText())));
        mvc.perform(put("/api/v1/admin/competitions/{id}", draft).with(manager)
            .contentType(MediaType.APPLICATION_JSON).content(editForm(title + "改", 0))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/admin/competitions/{id}/publish", draft).with(manager)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/competitions/{id}", draft)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.title").value(title + "改"))
            .andExpect(jsonPath("$.data.status").value("REGISTRATION"));
    }

    @Test void staleEditCannotOverwriteAnotherManagersUpdate() throws Exception {
        var first = authentication(user(true));
        var second = authentication(user(true));
        String id = json.readTree(mvc.perform(post("/api/v1/admin/competitions").with(first)
            .contentType(MediaType.APPLICATION_JSON).content(form("并行编辑验收")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data").path("id").asText();
        String path = "/api/v1/admin/competitions/{id}";
        mvc.perform(put(path, id).with(first).contentType(MediaType.APPLICATION_JSON).content(form("缺版本")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMPETITION_VERSION_REQUIRED"));
        mvc.perform(put(path, id).with(first).contentType(MediaType.APPLICATION_JSON).content(editForm("第一位保存", 0)))
            .andExpect(status().isOk());
        mvc.perform(put(path, id).with(second).contentType(MediaType.APPLICATION_JSON).content(editForm("旧版本覆盖", 0)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPETITION_VERSION_CONFLICT"));
        mvc.perform(get(path, id).with(second)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.title").value("第一位保存")).andExpect(jsonPath("$.data.version").value(1));
        mvc.perform(put(path, id).with(second).contentType(MediaType.APPLICATION_JSON).content(editForm("核对后再次编辑", 1)))
            .andExpect(status().isOk());
    }

    @Test void cancelledUnpublishedDraftStaysPrivate() throws Exception {
        var manager = authentication(user(true));
        String draft = json.readTree(mvc.perform(post("/api/v1/admin/competitions").with(manager)
            .contentType(MediaType.APPLICATION_JSON).content(form("取消草稿-" + UUID.randomUUID())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data").path("id").asText();
        mvc.perform(post("/api/v1/admin/competitions/{id}/cancel", draft).with(manager)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/competitions/{id}", draft)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/admin/competitions/{id}", draft).with(manager)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("CANCELLED"));
    }

    private UsernamePasswordAuthenticationToken user(boolean manager) {
        UUID id = UUID.randomUUID();
        String account = "qa_draft_" + id.toString().substring(0, 8);
        jdbc.update("insert into users(id,account,password_hash,status) values (?,?,?,'NORMAL')", id, account, "not-a-login-credential");
        if (manager) jdbc.update("""
            insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
            select ?,?,id,?,now() from organization_roles where code='MINISTER'
            """, UUID.randomUUID(), id, id);
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(id, account), null, List.of());
    }

    private byte[] editForm(String title, long version) throws Exception {
        var payload = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(form(title));
        payload.put("version", version);
        return json.writeValueAsBytes(payload);
    }

    private String form(String title) {
        return """
            {"title":"%s","type":"DAILY","format":"ROUND_ROBIN","scope":"PUBLIC","review":false,
             "maxParticipants":8,"bestOf":3,"location":"体育馆",
             "registrationStart":"2029-01-01T00:00:00Z","registrationEnd":"2029-01-02T00:00:00Z",
             "startTime":"2029-01-03T00:00:00Z"}
            """.formatted(title);
    }
}
