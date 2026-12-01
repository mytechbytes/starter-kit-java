package com.mytechbytes.starterkit.auth.repository;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.UserCredential;
import org.springframework.data.repository.Repository;

public interface UserCredentialRepository extends Repository<UserCredential, UUID> {

    UserCredential save(UserCredential credential);

    Optional<UserCredential> findById(UUID userId);

    void delete(UserCredential credential);
}
