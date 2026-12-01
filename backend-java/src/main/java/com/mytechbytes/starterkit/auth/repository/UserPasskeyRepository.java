package com.mytechbytes.starterkit.auth.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.UserPasskey;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserPasskeyRepository extends Repository<UserPasskey, UUID> {

    UserPasskey saveAndFlush(UserPasskey passkey);

    @Query("SELECT p FROM UserPasskey p WHERE p.userId = :userId ORDER BY p.createdAt, p.id")
    List<UserPasskey> of(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UserPasskey p WHERE p.userId = :userId AND p.id = :id")
    int remove(@Param("userId") UUID userId, @Param("id") UUID id);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UserPasskey p WHERE p.userId = :userId")
    void removeAll(@Param("userId") UUID userId);
}
