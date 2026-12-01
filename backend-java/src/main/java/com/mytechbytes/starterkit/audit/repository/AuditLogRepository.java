package com.mytechbytes.starterkit.audit.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.entity.AuditLog;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Adds to the record and reads it. It offers no way to change or remove an entry. */
public interface AuditLogRepository extends Repository<AuditLog, UUID> {

    AuditLog save(AuditLog entry);

    Optional<AuditLog> findById(UUID id);

    @Query("SELECT a FROM AuditLog a WHERE a.actorUserId = :actorId ORDER BY a.createdAt DESC, a.id DESC")
    List<AuditLog> doneBy(@Param("actorId") UUID actorId, Limit limit);

    /** What a person did to their account, and what was done to it. */
    @Query("""
            SELECT a FROM AuditLog a WHERE a.category IN ('security', 'account') AND a.action <> 'session.started'
            AND (a.actorUserId = :userId OR (a.targetType = 'user' AND a.targetId = :userId))""")
    Page<AuditLog> concerning(@Param("userId") UUID userId, Pageable page);
}
