package com.mytechbytes.starterkit.billing.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Coupon;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    boolean existsByCode(String code);

    /** Held while it is used, so that two cannot take its last use. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Coupon c WHERE c.code = :code")
    Optional<Coupon> held(@Param("code") String code);

    @Query("SELECT c FROM Coupon c ORDER BY c.active DESC, c.createdAt DESC, c.id")
    List<Coupon> inOrder();
}
