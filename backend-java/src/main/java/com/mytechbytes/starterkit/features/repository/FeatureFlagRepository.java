package com.mytechbytes.starterkit.features.repository;

import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.features.entity.FeatureFlag;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface FeatureFlagRepository extends Repository<FeatureFlag, String> {

    Optional<FeatureFlag> findById(String key);

    FeatureFlag saveAndFlush(FeatureFlag flag);

    void delete(FeatureFlag flag);

    /** Makes changes to the flags wait for each other until the transaction ends. */
    @Query(nativeQuery = true, value = "SELECT CAST(pg_advisory_xact_lock(hashtext('feature_flags')) AS text)")
    String lock();

    /**
     * Every row with who last changed it, by key. Each row: key, name, description, enabled, when, who, targeted, plans
     * and teams as text separated by commas, percent.
     */
    @Query(nativeQuery = true, value = """
            SELECT f.key, f.name, f.description, f.enabled, f.updated_at, COALESCE(p.display_name, ''), f.targeted,
                   array_to_string(f.plan_ids, ','), array_to_string(f.team_ids, ','), f.percent
            FROM feature_flags f LEFT JOIN user_profiles p ON p.user_id = f.updated_by ORDER BY f.key""")
    List<Object[]> rows();

    /** The first teams, by name, whose names hold the words: id and name. */
    @Query(nativeQuery = true, value = """
            SELECT id, name FROM teams WHERE deleted_at IS NULL AND NOT is_personal AND name ILIKE :pattern
            ORDER BY lower(name), id LIMIT 50""")
    List<Object[]> teams(@Param("pattern") String pattern);
}
