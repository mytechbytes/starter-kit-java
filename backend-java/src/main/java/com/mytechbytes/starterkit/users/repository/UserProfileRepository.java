package com.mytechbytes.starterkit.users.repository;

import java.util.UUID;
import java.util.Optional;

import com.mytechbytes.starterkit.users.entity.UserProfile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserProfileRepository extends Repository<UserProfile, UUID> {

    UserProfile save(UserProfile profile);

    Optional<UserProfile> findById(UUID userId);

    void flush();

    /** Held until the transaction ends, so that two changes of picture cannot leave one behind. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM UserProfile p WHERE p.userId = :userId")
    Optional<UserProfile> lock(@Param("userId") UUID userId);
}
