package com.mytechbytes.starterkit.notifications.repository;

import java.util.UUID;

import com.mytechbytes.starterkit.common.list.NativePage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/** A person's list of notifications. */
@Component
public class NotificationLists {

    @PersistenceContext
    private EntityManager database;

    /**
     * status is "" for the inbox (all not put away), "unread", "read", "archived" or "all". Each row: id, category,
     * event, title, body, link, team id, read, archived, made.
     */
    public NativePage.Rows of(UUID userId, String status, String category, String search, boolean descending, int limit,
            int offset) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT id, category, event_type, title, body, link, team_id, read_at, archived_at, created_at
                    FROM notifications WHERE user_id = :userId AND deleted_at IS NULL
                ) AS mine""").value("userId", userId);
        switch (status) {
            case "" -> page.where("archived_at IS NULL");
            case "unread" -> page.where("archived_at IS NULL").where("read_at IS NULL");
            case "read" -> page.where("archived_at IS NULL").where("read_at IS NOT NULL");
            case "archived" -> page.where("archived_at IS NOT NULL");
            case "all" -> { }
            default -> throw new IllegalArgumentException("unknown status");
        }
        if (!category.isEmpty()) {
            page.where("category = :category").value("category", category);
        }
        page.search(search, "title", "body");
        return page.read("created_at", descending, limit, offset);
    }
}
