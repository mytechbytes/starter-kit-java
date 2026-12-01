package com.mytechbytes.starterkit.maintenance.repository;

import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.maintenance.entity.MaintenanceSwitch;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface MaintenanceRepository extends Repository<MaintenanceSwitch, Boolean> {

    Optional<MaintenanceSwitch> findById(Boolean one);

    MaintenanceSwitch saveAndFlush(MaintenanceSwitch state);

    /** Makes changes to the switch wait for each other until the transaction ends. */
    @Query(nativeQuery = true, value = "SELECT CAST(pg_advisory_xact_lock(hashtext('maintenance')) AS text)")
    String lock();

    /** When the switch was last changed and by whom, by name. */
    @Query(nativeQuery = true, value = """
            SELECT m.updated_at, COALESCE(p.display_name, '') FROM maintenance m
            LEFT JOIN user_profiles p ON p.user_id = m.updated_by""")
    List<Object[]> lastChange();
}
