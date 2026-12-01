package com.mytechbytes.starterkit.integrations.webhooks.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.integrations.webhooks.entity.Webhook;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Webhooks of a deleted team are not found. */
public interface WebhookRepository extends Repository<Webhook, UUID> {

    long countByTeamId(UUID teamId);

    Webhook saveAndFlush(Webhook webhook);

    void delete(Webhook webhook);

    @Query(nativeQuery = true, value = """
            SELECT w.* FROM webhooks w JOIN teams t ON t.id = w.team_id AND t.deleted_at IS NULL WHERE w.id = :id""")
    Optional<Webhook> find(@Param("id") UUID id);

    /**
     * A team's webhooks, the oldest first. Each row: id, keeper, keeper's name, made, changed.
     */
    @Query(nativeQuery = true, value = """
            SELECT w.id, w.kept_by, COALESCE(p.display_name, ''), w.created_at, w.updated_at
            FROM webhooks w LEFT JOIN user_profiles p ON p.user_id = w.kept_by
            WHERE w.team_id = :teamId ORDER BY w.created_at, w.id""")
    List<Object[]> of(@Param("teamId") UUID teamId);

    /** The webhooks of a team that are on and want an event. */
    @Query(nativeQuery = true, value = """
            SELECT w.id FROM webhooks w JOIN teams t ON t.id = w.team_id AND t.deleted_at IS NULL
            WHERE w.team_id = :teamId AND w.enabled AND :event = ANY (w.events)""")
    List<UUID> subscribed(@Param("teamId") UUID teamId, @Param("event") String event);

    @Query(nativeQuery = true, value = """
            SELECT id, secret FROM webhooks WHERE id > :after ORDER BY id LIMIT 500""")
    List<Object[]> secretsAfter(@Param("after") UUID after);

    @Modifying
    @Query(nativeQuery = true, value = "UPDATE webhooks SET secret = :next WHERE id = :id AND secret = :was")
    void replaceSecret(@Param("id") UUID id, @Param("was") byte[] was, @Param("next") byte[] next);
}
