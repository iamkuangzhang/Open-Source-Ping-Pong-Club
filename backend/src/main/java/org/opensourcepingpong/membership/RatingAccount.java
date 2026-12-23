package org.opensourcepingpong.membership;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.opensourcepingpong.organization.OrganizationScope;

@Entity @Table(name="rating_accounts") @IdClass(RatingAccount.Key.class)
public class RatingAccount {
    public record Key(UUID organizationId, UUID userId) implements java.io.Serializable {}
    @Id @Column(name="organization_id") private UUID organizationId;
    @Id @Column(name="user_id") private UUID userId;
    @Column(name="current_rating") private int currentRating;
    @Column(name="highest_rating") private int highestRating;
    @Column(name="rated_matches") private int ratedMatches;
    private int wins, losses;
    @Version private long version;
    @Column(name="created_at") private Instant createdAt;
    @Column(name="updated_at") private Instant updatedAt;

    protected RatingAccount() {}
    public RatingAccount(UUID id) {
        organizationId=OrganizationScope.LEGACY_ID;
        userId=id;
        currentRating=highestRating=1400;
        createdAt=Instant.now();
        updatedAt=createdAt;
    }
    public int getCurrentRating() { return currentRating; }
}
