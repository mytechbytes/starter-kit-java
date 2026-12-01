package com.mytechbytes.starterkit.notifications.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.notifications.entity.NotificationEntity;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends Repository<NotificationEntity, UUID> {

    NotificationEntity save(NotificationEntity notification);

    /** What a person was told: title, body, category and when it was made, read and put away. */
    @Query(nativeQuery = true, value = """
            SELECT title, body, category, created_at, read_at, archived_at FROM notifications
            WHERE user_id = :userId ORDER BY created_at DESC, id DESC LIMIT 10000""")
    List<Object[]> copyOf(@Param("userId") UUID userId);

    /** The choices a person has made: category, channel, enabled. */
    @Query(nativeQuery = true,
            value = "SELECT category, channel, enabled FROM notification_preferences WHERE user_id = :userId")
    List<Object[]> choicesOf(@Param("userId") UUID userId);

    /** Wording an administrator put in place of the built-in one: subject and body. */
    @Query(nativeQuery = true, value = """
            SELECT subject, body FROM notification_templates
            WHERE event_type = :event AND channel = :channel AND locale = :locale""")
    List<Object[]> changedWording(@Param("event") String event, @Param("channel") String channel,
            @Param("locale") String locale);

    @Query(nativeQuery = true, value = """
            SELECT count(*) FROM notifications
            WHERE user_id = :userId AND read_at IS NULL AND archived_at IS NULL AND deleted_at IS NULL""")
    long unread(@Param("userId") UUID userId);

    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notifications SET read_at = now()
            WHERE user_id = :userId AND id IN (:ids) AND read_at IS NULL AND deleted_at IS NULL""")
    int markRead(@Param("userId") UUID userId, @Param("ids") List<UUID> ids);

    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notifications SET read_at = NULL
            WHERE user_id = :userId AND id IN (:ids) AND read_at IS NOT NULL AND deleted_at IS NULL""")
    int markUnread(@Param("userId") UUID userId, @Param("ids") List<UUID> ids);

    /** What is put away has been dealt with. */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notifications SET archived_at = now(), read_at = COALESCE(read_at, now())
            WHERE user_id = :userId AND id IN (:ids) AND archived_at IS NULL AND deleted_at IS NULL""")
    int archive(@Param("userId") UUID userId, @Param("ids") List<UUID> ids);

    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notifications SET archived_at = NULL
            WHERE user_id = :userId AND id IN (:ids) AND archived_at IS NOT NULL AND deleted_at IS NULL""")
    int restore(@Param("userId") UUID userId, @Param("ids") List<UUID> ids);

    /** The row stays for the deliveries that point to it; its words do not. */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notifications SET deleted_at = now(), title = '', body = '', link = NULL
            WHERE user_id = :userId AND id IN (:ids) AND deleted_at IS NULL""")
    int delete(@Param("userId") UUID userId, @Param("ids") List<UUID> ids);

    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notifications SET read_at = now()
            WHERE user_id = :userId AND read_at IS NULL AND archived_at IS NULL AND deleted_at IS NULL""")
    int readAll(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM notifications WHERE user_id = :userId")
    void removeAll(@Param("userId") UUID userId);

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM notification_preferences WHERE user_id = :userId")
    void removeChoices(@Param("userId") UUID userId);

    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO notification_preferences (user_id, category, channel, enabled)
            VALUES (:userId, :category, :channel, :enabled)
            ON CONFLICT (user_id, category, channel) DO UPDATE SET enabled = EXCLUDED.enabled, updated_at = now()""")
    void choose(@Param("userId") UUID userId, @Param("category") String category, @Param("channel") String channel,
            @Param("enabled") boolean enabled);

    /** Changed wording in a language: event, channel, subject, body and when. */
    @Query(nativeQuery = true, value = """
            SELECT event_type, channel, subject, body, updated_at FROM notification_templates
            WHERE locale = :locale ORDER BY event_type, channel""")
    List<Object[]> templatesIn(@Param("locale") String locale);

    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO notification_templates (event_type, channel, locale, subject, body, updated_by)
            VALUES (:event, :channel, :locale, :subject, :body, :by)
            ON CONFLICT (event_type, channel, locale) DO UPDATE
            SET subject = EXCLUDED.subject, body = EXCLUDED.body, updated_by = EXCLUDED.updated_by,
                updated_at = now()""")
    void saveTemplate(@Param("event") String event, @Param("channel") String channel, @Param("locale") String locale,
            @Param("subject") String subject, @Param("body") String body, @Param("by") UUID by);

    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM notification_templates
            WHERE event_type = :event AND channel = :channel AND locale = :locale""")
    int deleteTemplate(@Param("event") String event, @Param("channel") String channel,
            @Param("locale") String locale);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM notifications WHERE created_at < :before OR deleted_at < :deletedBefore""")
    int removeOld(@Param("before") Instant before, @Param("deletedBefore") Instant deletedBefore);
}
