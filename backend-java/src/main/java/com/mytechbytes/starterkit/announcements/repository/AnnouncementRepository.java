package com.mytechbytes.starterkit.announcements.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.announcements.entity.Announcement;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface AnnouncementRepository extends Repository<Announcement, UUID> {

    Optional<Announcement> findById(UUID id);

    Announcement saveAndFlush(Announcement announcement);

    void delete(Announcement announcement);

    long count();

    /**
     * All of them, the latest to start first. Each row: id, level, start, texts, role id, role name, end, writer's
     * name, changed.
     */
    @Query(nativeQuery = true, value = """
            SELECT a.id, a.level, a.starts_at, CAST(a.texts AS text), a.role_id, COALESCE(r.name, ''), a.ends_at,
                   COALESCE(p.display_name, ''), a.updated_at
            FROM announcements a
            LEFT JOIN roles r ON r.id = a.role_id
            LEFT JOIN user_profiles p ON p.user_id = a.created_by
            ORDER BY a.starts_at DESC, a.id DESC LIMIT :most OFFSET :skip""")
    List<Object[]> page(@Param("most") int most, @Param("skip") long skip);

    /** Those running now that are for everyone or the role, and that the person has not put away. */
    @Query(nativeQuery = true, value = """
            SELECT a.* FROM announcements a
            WHERE a.starts_at <= :now AND (a.ends_at IS NULL OR a.ends_at > :now)
              AND (a.role_id IS NULL OR a.role_id = :roleId)
              AND NOT EXISTS (SELECT 1 FROM announcement_dismissals d
                              WHERE d.announcement_id = a.id AND d.user_id = :userId)
            ORDER BY a.starts_at DESC, a.id DESC LIMIT :most""")
    List<Announcement> current(@Param("userId") UUID userId, @Param("roleId") UUID roleId, @Param("now") Instant now,
            @Param("most") int most);

    /** Notes that the person put one away; again changes nothing. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO announcement_dismissals (announcement_id, user_id) VALUES (:id, :userId)
            ON CONFLICT DO NOTHING""")
    void dismiss(@Param("id") UUID id, @Param("userId") UUID userId);
}
