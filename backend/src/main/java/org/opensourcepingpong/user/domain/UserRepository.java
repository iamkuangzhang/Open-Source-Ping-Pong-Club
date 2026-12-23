package org.opensourcepingpong.user.domain;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByAccount(String account);
    Optional<User> findByLoginPhone(String phone);
    Optional<User> findByLoginEmail(String email);
    boolean existsByAccount(String account);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select u from User u where u.id=:id")
    Optional<User> findForPasswordChange(@Param("id") UUID id);
    boolean existsByIdAndStatusAndCredentialVersion(UUID id, UserStatus status, long version);
}
