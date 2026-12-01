package com.mytechbytes.starterkit.users.repository;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.users.entity.User;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends Repository<User, UUID> {

    User saveAndFlush(User user);

    void flush();

    Optional<User> findById(UUID id);

    @Query("SELECT u FROM User u WHERE lower(u.email) = lower(:email) AND u.deletedAt IS NULL")
    Optional<User> findByEmail(@Param("email") String email);

    @Query("SELECT u FROM User u WHERE u.phone = :phone AND u.deletedAt IS NULL")
    Optional<User> findByPhone(@Param("phone") String phone);

    /** An account held until the transaction ends. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT u FROM User u WHERE u.id = :id")
    java.util.Optional<com.mytechbytes.starterkit.users.entity.User> lock(
            @org.springframework.data.repository.query.Param("id") java.util.UUID id);
}
