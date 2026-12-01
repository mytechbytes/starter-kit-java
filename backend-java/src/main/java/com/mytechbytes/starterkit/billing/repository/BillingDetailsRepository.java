package com.mytechbytes.starterkit.billing.repository;

import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.BillingDetails;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingDetailsRepository extends JpaRepository<BillingDetails, UUID> {
}
