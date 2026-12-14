package org.opensourcepingpong.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UserAvatarIntegrationTest {
    private static final String PATH="/api/v1/users/me/with-avatar";
    private static final byte[] PNG=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/O9UAAAAASUVORK5CYII=");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager entities;

    @Test void authenticatedAlbumImageAndProfileSaveTogetherAndReplaceOnlyTheOwnersAvatar() throws Exception {
        UUID owner=user(), other=user();
        var image=new MockMultipartFile("file","avatar.png","image/png",PNG);
        mvc.perform(multipart(PATH).file(image).param("nickname","New name")).andExpect(status().isUnauthorized());
        String first=save(owner,image,"New name","New bio");
        assertEquals("New name",jdbc.queryForObject("select nickname from user_profiles where user_id=?",String.class,owner));
        assertEquals("New bio",jdbc.queryForObject("select bio from user_profiles where user_id=?",String.class,owner));
        mvc.perform(get("/api/v1"+first)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
            .andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(content().bytes(PNG));
        mvc.perform(get("/api/v1/users/{id}/public",owner)).andExpect(status().isOk()).andExpect(jsonPath("$.data.avatarUrl").value(first));
        mvc.perform(put("/api/v1/users/me").with(as(other)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("nickname","Other","avatarUrl",first)))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/users/me").with(as(owner)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"nickname\":\"Text edit\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.avatarUrl").value(first));

        String replacement=save(owner,new MockMultipartFile("file","camera.png","application/octet-stream",PNG),"Replacement","Saved");
        mvc.perform(get("/api/v1"+first)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1"+replacement)).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select count(*) from user_avatars where user_id=?",Integer.class,owner));
        assertEquals("Existing",jdbc.queryForObject("select nickname from user_profiles where user_id=?",String.class,other));
    }

    @Test void invalidImageOrProfileDoesNotChangeEitherAvatarOrNickname() throws Exception {
        UUID id=user();
        var invalid=new MockMultipartFile("file","safe.png","image/png","not a picture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart(PATH).file(invalid).with(as(id)).param("nickname","Rejected"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_AVATAR"));
        var valid=new MockMultipartFile("file","avatar.png","image/png",PNG);
        mvc.perform(multipart(PATH).file(valid).with(as(id)).param("nickname","  ")).andExpect(status().isBadRequest());
        var oversized=new MockMultipartFile("file","large.png","image/png",new byte[3*1024*1024+1]);
        mvc.perform(multipart(PATH).file(oversized).with(as(id)).param("nickname","Rejected"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_AVATAR"));
        assertEquals("Existing",jdbc.queryForObject("select nickname from user_profiles where user_id=?",String.class,id));
        assertEquals(0,jdbc.queryForObject("select count(*) from user_avatars where user_id=?",Integer.class,id));
    }

    private String save(UUID id, MockMultipartFile image,String name,String bio) throws Exception {
        var response=mvc.perform(multipart(PATH).file(image).with(as(id)).param("nickname",name).param("bio",bio))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.avatarUrl").isNotEmpty()).andReturn().getResponse();
        entities.flush();
        return json.readTree(response.getContentAsByteArray()).at("/data/avatarUrl").asText();
    }

    private UUID user() {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into users(id,account,password_hash,status) values (?,?,?,'NORMAL')",id,"avatar_"+id.toString().substring(0,12),"unused-by-test");
        jdbc.update("insert into user_profiles(user_id,nickname) values (?,?)",id,"Existing");
        return id;
    }

    private RequestPostProcessor as(UUID id) {
        return authentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(id,"qa_avatar"),null,List.of()));
    }
}
