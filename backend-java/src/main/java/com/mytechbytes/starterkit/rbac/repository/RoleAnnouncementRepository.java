package com.mytechbytes.starterkit.rbac.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.rbac.entity.RoleAnnouncement;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RoleAnnouncementRepository extends Repository<RoleAnnouncement, UUID> {

    /** Editing a role again before everyone is told starts over. */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO role_announcements (role_id, editor_id) VALUES (:roleId, :editorId)
            ON CONFLICT (role_id) DO UPDATE SET editor_id = EXCLUDED.editor_id,
                after_id = '00000000-0000-0000-0000-000000000000', created_at = now()""")
    void announce(@Param("roleId") UUID roleId, @Param("editorId") UUID editorId);

    /** The oldest waiting, held until the transaction ends; another worker takes the next. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM role_announcements ORDER BY created_at, role_id LIMIT 1 FOR UPDATE SKIP LOCKED""")
    Optional<RoleAnnouncement> claim();

    void delete(RoleAnnouncement announcement);

    /** The active accounts holding a platform role, after one already told. */
    @Query(nativeQuery = true, value = """
            SELECT u.id FROM user_roles ur JOIN users u ON u.id = ur.user_id
            WHERE ur.role_id = :roleId AND u.status = 'active' AND u.deleted_at IS NULL AND u.id > :after
            ORDER BY u.id LIMIT :most""")
    List<UUID> platformHolders(@Param("roleId") UUID roleId, @Param("after") UUID after, @Param("most") int most);

    /**
     * The memberships in use of a team role, after one already told. Each row: membership id, user id, team id, team
     * name.
     */
    @Query(nativeQuery = true, value = """
            SELECT m.id, m.user_id, t.id, t.name FROM team_member_roles mr
            JOIN team_members m ON m.id = mr.member_id AND m.status = 'active'
            JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
            JOIN users u ON u.id = m.user_id AND u.status = 'active' AND u.deleted_at IS NULL
            WHERE mr.role_id = :roleId AND m.id > :after ORDER BY m.id LIMIT :most""")
    List<Object[]> teamHolders(@Param("roleId") UUID roleId, @Param("after") UUID after, @Param("most") int most);
}
