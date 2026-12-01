package com.mytechbytes.starterkit.auth.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.UserIdentity;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserIdentityRepository extends Repository<UserIdentity, UUID> {

    UserIdentity saveAndFlush(UserIdentity identity);

    @Query("SELECT i FROM UserIdentity i WHERE i.userId = :userId ORDER BY i.createdAt, i.provider")
    List<UserIdentity> of(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UserIdentity i WHERE i.userId = :userId AND i.provider = :provider")
    int remove(@Param("userId") UUID userId, @Param("provider") String provider);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM UserIdentity i WHERE i.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    @Query("SELECT i FROM UserIdentity i WHERE i.issuer = :issuer AND i.subject = :subject")
    Optional<UserIdentity> find(@Param("issuer") String issuer, @Param("subject") String subject);
}
