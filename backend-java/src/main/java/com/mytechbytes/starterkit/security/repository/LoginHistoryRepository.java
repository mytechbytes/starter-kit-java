package com.mytechbytes.starterkit.security.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.security.entity.LoginHistory;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface LoginHistoryRepository extends Repository<LoginHistory, UUID> {

    LoginHistory save(LoginHistory entry);

    @Query("SELECT l FROM LoginHistory l WHERE l.userId = :userId")
    Page<LoginHistory> of(@Param("userId") UUID userId, Pageable page);

    @Query("SELECT l FROM LoginHistory l WHERE l.userId = :userId AND l.success = :success")
    Page<LoginHistory> of(@Param("userId") UUID userId, @Param("success") boolean success, Pageable page);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM login_history WHERE user_id = :userId")
    void removeAll(@Param("userId") UUID userId);

    /** What the browsers of an account's latest successful sign-ins said of themselves. */
    @Query("""
            SELECT coalesce(l.userAgent, '') FROM LoginHistory l
            WHERE l.userId = :userId AND l.success = true ORDER BY l.createdAt DESC""")
    List<String> successfulAgents(@Param("userId") UUID userId, Limit limit);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM login_history WHERE created_at < :before""")
    int removeOlder(@Param("before") Instant before);
}
