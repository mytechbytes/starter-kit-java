package com.mytechbytes.starterkit.billing.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Subscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

    @Query("SELECT s FROM Subscription s WHERE s.teamId = :teamId AND s.status = 'active'")
    Optional<Subscription> running(@Param("teamId") UUID teamId);

    /** The team a subscription is of, without taking the subscription up: its team is locked first. */
    @Query("SELECT s.teamId FROM Subscription s WHERE s.id = :id")
    Optional<UUID> teamOf(@Param("id") UUID id);

    /** Running subscriptions whose next period has begun, of teams still in use: id and team. */
    @Query(nativeQuery = true, value = """
            SELECT s.id, s.team_id FROM subscriptions s
            JOIN teams t ON t.id = s.team_id AND t.deleted_at IS NULL AND t.archived_at IS NULL
            WHERE s.status = 'active' AND s.period_end <= :today
            ORDER BY s.period_end, s.id
            LIMIT :most""")
    List<Object[]> due(@Param("today") LocalDate today, @Param("most") int most);

    long countByCouponId(UUID couponId);

    /** How often each coupon has been used: coupon and count. */
    @Query("SELECT s.couponId, count(s) FROM Subscription s WHERE s.couponId IS NOT NULL GROUP BY s.couponId")
    List<Object[]> couponUses();

    /** Whether a team has had a free trial: it gets one. */
    boolean existsByTeamIdAndTrialEndsOnIsNotNull(UUID teamId);

    /** Running trials ending soon whose teams have not been told: id and team. */
    @Query(nativeQuery = true, value = """
            SELECT s.id, s.team_id FROM subscriptions s
            JOIN teams t ON t.id = s.team_id AND t.deleted_at IS NULL AND t.archived_at IS NULL
            WHERE s.status = 'active' AND s.trial_told_at IS NULL
              AND s.trial_ends_on > :today AND s.trial_ends_on <= :until
            ORDER BY s.trial_ends_on, s.id
            LIMIT :most""")
    List<Object[]> trialsEnding(@Param("today") LocalDate today, @Param("until") LocalDate until,
            @Param("most") int most);

    /** How many teams are on each plan: plan and count. */
    @Query("SELECT s.planId, count(s) FROM Subscription s WHERE s.status = 'active' GROUP BY s.planId")
    List<Object[]> subscribers();
}
