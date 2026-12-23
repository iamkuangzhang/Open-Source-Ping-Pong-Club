package org.opensourcepingpong.membership;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

interface MembershipApplicationRepository extends JpaRepository<MembershipApplication, UUID> {
    boolean existsByUserIdAndStatus(UUID id, ApplicationStatus status);
    List<MembershipApplication> findByStatusOrderByCreatedAtAsc(ApplicationStatus status);
    List<MembershipApplication> findTop100ByStatusOrderByReviewedAtDescIdAsc(ApplicationStatus status);
    Optional<MembershipApplication> findFirstByUserIdOrderByCreatedAtDescIdDesc(UUID userId);
    Optional<MembershipApplication> findFirstByUserIdAndStatusOrderByCreatedAtDescIdDesc(UUID userId, ApplicationStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from MembershipApplication a where a.id = :id")
    Optional<MembershipApplication> findForReview(@Param("id") UUID id);
}
interface MembershipRepository extends JpaRepository<Membership,UUID>{Optional<Membership> findByUserId(UUID userId); boolean existsByUserId(UUID userId);}
interface RatingAccountRepository extends JpaRepository<RatingAccount,RatingAccount.Key>{}
interface RatingLedgerRepository extends JpaRepository<RatingLedger,UUID>{}
