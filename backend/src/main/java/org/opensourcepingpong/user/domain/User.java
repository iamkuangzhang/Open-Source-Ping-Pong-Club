package org.opensourcepingpong.user.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name = "users")
public class User {
    @Id private UUID id;
    @Column(nullable = false, unique = true, length = 32) private String account;
    @Column(name = "password_hash", nullable = false) private String passwordHash;
    @Column(name = "login_phone", length = 16) private String loginPhone;
    @Column(name = "login_phone_verified", nullable = false) private boolean loginPhoneVerified;
    @Column(name = "login_email", length = 254) private String loginEmail;
    @Column(name = "credential_version", nullable = false) private long credentialVersion;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private UserStatus status;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    protected User() {}
    public User(String account, String passwordHash) { this.id=UUID.randomUUID(); this.account=account; this.passwordHash=passwordHash; this.status=UserStatus.NORMAL; this.createdAt=Instant.now(); this.updatedAt=this.createdAt; }
    public UUID getId(){return id;} public String getAccount(){return account;} public String getPasswordHash(){return passwordHash;} public UserStatus getStatus(){return status;}
    public long getCredentialVersion() { return credentialVersion; }
    public String getLoginPhone() { return loginPhone; }
    public boolean isLoginPhoneVerified() { return loginPhoneVerified; }
    public String getLoginEmail() { return loginEmail; }
    public void setRegistrationPhone(String phone) { loginPhone=phone; loginPhoneVerified=false; updatedAt=Instant.now(); }
    public void bindPhone(String phone) { loginPhone=phone; loginPhoneVerified=true; updatedAt=Instant.now(); }
    public void bindEmail(String email) { loginEmail=email; updatedAt=Instant.now(); }
    public void changePassword(String hash) { passwordHash=hash; credentialVersion++; updatedAt=Instant.now(); }
}
