package com.mytechbytes.starterkit.admin.repository;

import java.util.Optional;

import com.mytechbytes.starterkit.admin.entity.SystemSetting;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface SystemSettingRepository extends Repository<SystemSetting, String> {

    @Query(nativeQuery = true, value = "SELECT value::text FROM system_settings WHERE key = :key")
    Optional<String> valueOf(@Param("key") String key);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE system_settings SET value = CAST(:value AS jsonb), updated_by = :by WHERE key = :key""")
    void set(@Param("key") String key, @Param("value") String value, @Param("by") java.util.UUID by);
}
