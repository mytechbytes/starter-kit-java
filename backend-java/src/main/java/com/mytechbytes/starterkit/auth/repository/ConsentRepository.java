package com.mytechbytes.starterkit.auth.repository;

import java.net.InetAddress;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.Consent;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface ConsentRepository extends Repository<Consent, UUID> {

    /** What a person accepted: document, version and when. */
    @Query(nativeQuery = true, value = """
            SELECT document, version, accepted_at FROM consents WHERE user_id = :userId
            ORDER BY accepted_at, document""")
    List<Object[]> of(@Param("userId") UUID userId);

    @Modifying
    @Query(nativeQuery = true, value = "UPDATE consents SET ip = NULL WHERE user_id = :userId")
    void forgetAddresses(@Param("userId") UUID userId);

    /** Notes an acceptance, once for each version. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO consents (id, user_id, document, version, ip)
            VALUES (:id, :userId, :document, :version, CAST(:ip AS inet))
            ON CONFLICT ON CONSTRAINT consents_once_key DO NOTHING""")
    void add(@Param("id") UUID id, @Param("userId") UUID userId, @Param("document") String document,
            @Param("version") String version, @Param("ip") String ip);
}
