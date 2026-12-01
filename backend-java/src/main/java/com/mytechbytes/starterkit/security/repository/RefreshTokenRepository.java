package com.mytechbytes.starterkit.security.repository;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.security.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends Repository<RefreshToken, UUID> {

    RefreshToken saveAndFlush(RefreshToken token);

    /** Held until the transaction ends, so that uses made at once are taken one after another. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM RefreshToken t WHERE t.tokenHash = :hash")
    Optional<RefreshToken> lockByHash(@Param("hash") byte[] hash);

    void flush();
}
