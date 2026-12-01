package com.mytechbytes.starterkit.billing.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.InvoiceItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, UUID> {

    @Query("SELECT i FROM InvoiceItem i WHERE i.invoiceId = :invoiceId ORDER BY i.position")
    List<InvoiceItem> of(@Param("invoiceId") UUID invoiceId);

    /** A draft's lines are replaced as a whole. The database refuses this for an issued invoice. */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM InvoiceItem i WHERE i.invoiceId = :invoiceId")
    void clear(@Param("invoiceId") UUID invoiceId);
}
