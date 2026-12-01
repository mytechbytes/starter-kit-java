package com.mytechbytes.starterkit.billing.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Plan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PlanRepository extends JpaRepository<Plan, UUID> {

    @Query("SELECT p FROM Plan p ORDER BY p.active DESC, p.priceMinor, lower(p.name), p.id")
    List<Plan> inOrder();

    boolean existsByCode(String code);
}
