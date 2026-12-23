package org.opensourcepingpong.auth;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.user.domain.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContactIdentityService {
    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final PasswordEncoder passwords;
    private final ContactCodes codes;
    private final AuthService sessions;
    private final JdbcTemplate jdbc;
    private final ThreadPoolTaskExecutor recovery;

    ContactIdentityService(UserRepository users, UserProfileRepository profiles, PasswordEncoder passwords, ContactCodes codes,
                           AuthService sessions, JdbcTemplate jdbc,
                           @org.springframework.beans.factory.annotation.Qualifier("contactRecoveryExecutor") ThreadPoolTaskExecutor recovery) {
        this.users=users; this.profiles=profiles; this.passwords=passwords; this.codes=codes;
        this.sessions=sessions; this.jdbc=jdbc; this.recovery=recovery;
    }

    @Transactional
    AuthDtos.TokenResponse register(AuthDtos.RegisterRequest request) {
        String phone = ContactCodes.phone(request.phone());
        String nickname = request.nickname().strip();
        if (nickname.isEmpty()) throw new BusinessException(HttpStatus.BAD_REQUEST,"AUTH_NICKNAME_REQUIRED","请输入昵称");
        if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from nickname_reservations where nickname_key=lower(?))",Boolean.class,nickname))) {
            throw new BusinessException(HttpStatus.CONFLICT,"AUTH_NICKNAME_EXISTS","这个昵称已被使用，请换一个");
        }
        requirePassword(request.password());
        if (users.findByLoginPhone(phone).isPresent()) {
            throw new BusinessException(HttpStatus.CONFLICT,"AUTH_CONTACT_UNAVAILABLE","此手机号暂无法注册，可尝试登录");
        }
        User user = new User("u"+UUID.randomUUID().toString().replace("-","").substring(0,31), passwords.encode(request.password()));
        user.setRegistrationPhone(phone);
        users.saveAndFlush(user);
        profiles.saveAndFlush(new UserProfile(user.getId(),nickname));
        return sessions.tokens(user);
    }

    Contacts contacts(UUID id) {
        User user = users.findById(id).orElseThrow(ContactIdentityService::unavailableAccount);
        return contactView(user);
    }

    UUID sendBinding(UUID id, String address, String remote) { return send(ContactCodes.address(address),"bind",id,remote); }

    @Transactional
    Contacts bind(UUID id, ContactIdentityController.Binding request) {
        User user = enabledLocked(id);
        if (request.password().getBytes(StandardCharsets.UTF_8).length>72 || !passwords.matches(request.password(),user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"CURRENT_PASSWORD_INVALID","当前密码不正确");
        }
        String address = ContactCodes.address(request.address());
        codes.verify(request.challengeId(),address,"bind",id,request.code());
        if (address.contains("@")) user.bindEmail(address); else user.bindPhone(address);
        users.flush();
        return contactView(user);
    }

    UUID sendRecovery(String raw, String remote) {
        String address = ContactCodes.address(raw);
        codes.reserve(address,remote);
        UUID id = UUID.randomUUID();
        try {
            recovery.execute(() -> {
                try {
                    find(address).filter(user -> canRecoverWith(user,address))
                        .ifPresent(user -> codes.send(id,address,"reset:"+user.getCredentialVersion(),user.getId()));
                } catch (Exception ignored) { /* A delivery failure must not reveal whether the account exists. */ }
            });
        } catch (TaskRejectedException busy) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,"AUTH_VERIFICATION_UNAVAILABLE","暂时无法发送验证码，请稍后再试");
        }
        return id;
    }

    @Transactional
    void reset(ContactIdentityController.Reset request) {
        requirePassword(request.password());
        String address = ContactCodes.address(request.address());
        User user = find(address).flatMap(found -> users.findForPasswordChange(found.getId()))
            .filter(found -> canRecoverWith(found,address))
            .orElseThrow(() -> new BusinessException(HttpStatus.BAD_REQUEST,"AUTH_CODE_INVALID","验证码错误或已失效"));
        codes.verify(request.challengeId(),address,"reset:"+user.getCredentialVersion(),user.getId(),request.code());
        user.changePassword(passwords.encode(request.password()));
    }

    private UUID send(String address, String purpose, UUID user, String remote) {
        codes.reserve(address,remote);
        UUID id=UUID.randomUUID();
        codes.send(id,address,purpose,user);
        return id;
    }
    private Optional<User> find(String address) { return address.contains("@") ? users.findByLoginEmail(address) : users.findByLoginPhone(address); }
    private static boolean canRecoverWith(User user,String address) {
        return user.getStatus()==UserStatus.NORMAL && (address.contains("@") ? address.equals(user.getLoginEmail())
            : user.isLoginPhoneVerified() && address.equals(user.getLoginPhone()));
    }
    private static Contacts contactView(User user) {
        return new Contacts(mask(user.getLoginPhone()), mask(user.getLoginEmail()), user.isLoginPhoneVerified());
    }
    private User enabledLocked(UUID id) { return users.findForPasswordChange(id).filter(u -> u.getStatus()==UserStatus.NORMAL)
        .orElseThrow(ContactIdentityService::unavailableAccount); }
    private static BusinessException unavailableAccount() { return new BusinessException(HttpStatus.UNAUTHORIZED,"AUTH_TOKEN_EXPIRED","请重新登录"); }
    private static void requirePassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length>72) throw new BusinessException(HttpStatus.BAD_REQUEST,
            "NEW_PASSWORD_INVALID","密码的 UTF-8 编码不能超过 72 字节");
    }
    private static String mask(String text) {
        if (text==null) return null;
        int at=text.indexOf('@');
        return at>=0 ? text.substring(0,1)+"***"+text.substring(at) : text.substring(0,6)+"****"+text.substring(text.length()-4);
    }
    record Contacts(String phone,String email,boolean phoneVerified) {}
}

@Configuration(proxyBeanMethods=false)
class ContactRecoveryConfiguration {
    @Bean(name="contactRecoveryExecutor", defaultCandidate=false)
    ThreadPoolTaskExecutor contactRecoveryExecutor() {
        var executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("contact-recovery-");
        return executor;
    }
}
