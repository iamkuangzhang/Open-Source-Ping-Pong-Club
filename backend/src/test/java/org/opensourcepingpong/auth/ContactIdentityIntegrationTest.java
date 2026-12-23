package org.opensourcepingpong.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.after;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContactIdentityIntegrationTest {
    private static final String ROOT="/api/v1", AUTH=ROOT+"/auth", CONTACT=ROOT+"/users/me/login-contacts";
    private static final String PASSWORD="fixture-password-1", NEW_PASSWORD="fixture-password-2";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;
    @MockitoBean ContactCodeRelay relay;
    final Map<String,String> delivered=new ConcurrentHashMap<>();

    @BeforeEach void capture() {
        doAnswer(call -> { delivered.put(call.getArgument(1),call.getArgument(2)); return null; })
            .when(relay).send(anyString(),anyString(),anyString(),anyString());
    }

    @Test void registrationDoesNotUseSmsAndPreservesNicknameAndPhoneUniqueness() throws Exception {
        String name="球友"+UUID.randomUUID().toString().substring(0,8)+"Ab";
        String phone=phone();
        request(post(AUTH+"/register"),Map.of("account","obsolete","nickname",name,"password",PASSWORD)).andExpect(status().isBadRequest());
        request(post(AUTH+"/register/code"),Map.of("address",phone)).andExpect(status().isNotFound());
        String bearer=bearer(register(phone,name));
        String id=data(mvc.perform(get(ROOT+"/users/me").header("Authorization",bearer))).get("id").asText();
        String hash=jdbc.queryForObject("select password_hash from users where id=?",String.class,UUID.fromString(id));
        assertTrue(passwords.matches(PASSWORD,hash));
        assertFalse(jdbc.queryForObject("select login_phone_verified from users where id=?",Boolean.class,UUID.fromString(id)));
        register("+86"+phone,name+"2").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUTH_CONTACT_UNAVAILABLE"));
        login(phone,PASSWORD).andExpect(status().isOk());
        login(phone,NEW_PASSWORD).andExpect(status().isUnauthorized());

        String other=phone();
        register(other," "+name.toLowerCase()+" ").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("AUTH_NICKNAME_EXISTS"));
        String otherBearer=bearer(register(other,name+"3"));
        request(put(ROOT+"/users/me").header("Authorization",otherBearer),Map.of("nickname",name)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("AUTH_NICKNAME_EXISTS"));
        mvc.perform(get(ROOT+"/users/"+id+"/public")).andExpect(jsonPath("$.data.loginPhone").doesNotExist())
            .andExpect(jsonPath("$.data.loginEmail").doesNotExist());
        verifyNoInteractions(relay);
    }

    @Test void unverifiedSignupPhoneCannotRecoverButCanBeVerifiedLater() throws Exception {
        String phone=phone();
        String bearer=bearer(register(phone,"phone_"+UUID.randomUUID().toString().substring(0,8)));
        mvc.perform(get(CONTACT).header("Authorization",bearer)).andExpect(jsonPath("$.data.phoneVerified").value(false));
        String resetTicket=challenge(AUTH+"/recovery/code",phone,null);
        verify(relay,after(350).never()).send(org.mockito.ArgumentMatchers.eq("sms"),org.mockito.ArgumentMatchers.eq("+86"+phone),anyString(),org.mockito.ArgumentMatchers.eq("reset"));
        request(post(AUTH+"/recovery"),Map.of("address",phone,"challengeId",resetTicket,"code","123456","password",NEW_PASSWORD))
            .andExpect(status().isBadRequest());
        clearCooldown("+86"+phone);
        String ticket=challenge(CONTACT+"/code",phone,bearer);
        bind(bearer,phone,ticket,PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.data.phoneVerified").value(true));
        clearCooldown("+86"+phone);
        challenge(AUTH+"/recovery/code",phone,null);
        verify(relay,org.mockito.Mockito.timeout(3000)).send(org.mockito.ArgumentMatchers.eq("sms"),org.mockito.ArgumentMatchers.eq("+86"+phone),anyString(),org.mockito.ArgumentMatchers.eq("reset"));
    }

    @Test void concurrentRefreshHasOneWinnerAndLogoutRevokesItsReplacement() throws Exception {
        String initial = data(register(phone(), "rotation_"+UUID.randomUUID().toString().substring(0,8)))
            .get("refreshToken").asText();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var refresh = (java.util.concurrent.Callable<org.springframework.mock.web.MockHttpServletResponse>) () -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return request(post(AUTH+"/refresh"), Map.of("refreshToken",initial)).andReturn().getResponse();
            };
            var a = pool.submit(refresh);
            var b = pool.submit(refresh);
            start.countDown();
            var first = a.get(10, TimeUnit.SECONDS);
            var second = b.get(10, TimeUnit.SECONDS);
            assertEquals(java.util.List.of(200,401), java.util.stream.Stream.of(first.getStatus(), second.getStatus()).sorted().toList());
            var success = first.getStatus()==200 ? first : second;
            var denied = first.getStatus()==401 ? first : second;
            assertEquals("AUTH_TOKEN_EXPIRED",json.readTree(denied.getContentAsString()).at("/code").asText());
            String next = json.readTree(success.getContentAsString()).at("/data/refreshToken").asText();
            assertFalse(next.isBlank());
            assertNotEquals(initial, next);
            request(post(AUTH+"/logout"), Map.of("refreshToken",next)).andExpect(status().isOk());
            request(post(AUTH+"/refresh"), Map.of("refreshToken",next)).andExpect(status().isUnauthorized());
        }
    }

    @Test void usernamesCannotLogInAndVerifiedEmailCanRecoverPassword() throws Exception {
        mvc.perform(get(CONTACT)).andExpect(status().isUnauthorized());
        UUID id=UUID.randomUUID();
        String old="old_"+id.toString().substring(0,8), phone=phone(), email=old+"@example.invalid";
        jdbc.update("insert into users(id,account,password_hash,status) values(?,?,?,'NORMAL')",id,old,passwords.encode(PASSWORD));
        jdbc.update("insert into user_profiles(user_id,nickname) values(?,?)",id,old);
        request(post(AUTH+"/login"),Map.of("account",old,"password",PASSWORD)).andExpect(status().isBadRequest());
        request(post(AUTH+"/login"),Map.of("identifier",old,"password",PASSWORD,"legacy",true)).andExpect(status().isUnauthorized());
        String current=bearer(register(phone,old+"_verified"));

        String mailTicket=challenge(CONTACT+"/code",email,current);
        login(email,PASSWORD).andExpect(status().isUnauthorized());
        bind(current,email,mailTicket,NEW_PASSWORD).andExpect(status().isUnprocessableEntity());
        bind(current,email,mailTicket,PASSWORD).andExpect(status().isOk());
        login(email.toUpperCase(),PASSWORD).andExpect(status().isOk());
        request(post(AUTH+"/recovery/code"),Map.of("address",email)).andExpect(status().isTooManyRequests());
        clearCooldown(email);
        delivered.remove(email);
        String resetTicket=challenge(AUTH+"/recovery/code",email,null);
        // The recovery request is asynchronous. Capture the notification for this request.
        long deadline=System.nanoTime()+java.time.Duration.ofSeconds(5).toNanos();
        while (!delivered.containsKey(email) && System.nanoTime()<deadline) Thread.sleep(20);
        request(post(AUTH+"/recovery"),Map.of("address",email,"challengeId",resetTicket,"code",delivered.get(email),"password",NEW_PASSWORD))
            .andExpect(status().isOk());
        login(email,PASSWORD).andExpect(status().isUnauthorized());
        login(email,NEW_PASSWORD).andExpect(status().isOk());
        mvc.perform(get(CONTACT).header("Authorization",current)).andExpect(status().isUnauthorized());
    }

    private ResultActions bind(String token,String address,String challenge,String pass) throws Exception {
        return request(put(CONTACT).header("Authorization",token),Map.of("address",address,"challengeId",challenge,
            "code",delivered.get(address.contains("@")?address:"+86"+address),"password",pass));
    }
    private ResultActions register(String phone,String name) throws Exception {
        return request(post(AUTH+"/register"),Map.of("phone",phone,"password",PASSWORD,"nickname",name));
    }
    private void clearCooldown(String address) throws Exception {
        redis.delete("contact:cooldown:"+java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(address.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }
    private ResultActions login(String address,String pass) throws Exception {
        return request(post(AUTH+"/login"),Map.of("identifier",address,"password",pass));
    }
    private String challenge(String path,String address,String token) throws Exception {
        MockHttpServletRequestBuilder builder=post(path);
        if(token!=null) builder.header("Authorization",token);
        builder.with(req -> { req.setRemoteAddr("org-contact-test-"+UUID.randomUUID()); return req; });
        return data(request(builder,Map.of("address",address))).get("challengeId").asText();
    }
    private ResultActions request(MockHttpServletRequestBuilder builder,Object body) throws Exception {
        return mvc.perform(builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }
    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).get("data");
    }
    private String bearer(ResultActions result) throws Exception { return "Bearer "+data(result).get("accessToken").asText(); }
    private static String phone() { return "139"+String.format(java.util.Locale.ROOT,"%08d",new java.security.SecureRandom().nextInt(100_000_000)); }
}
