package com.mytechbytes.starterkit.features.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** What is stored about a flag. A built-in feature has a row only once someone has switched it. */
@Entity
@Table(name = "feature_flags")
public class FeatureFlag {

    @Id
    @Column(name = "key")
    private String key;

    @Column(nullable = false)
    private String name = "";

    @Column(nullable = false)
    private String description = "";

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(nullable = false)
    private boolean targeted;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "plan_ids", nullable = false)
    private UUID[] planIds = new UUID[0];

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "team_ids", nullable = false)
    private UUID[] teamIds = new UUID[0];

    @Column(nullable = false)
    private short percent;

    protected FeatureFlag() {
    }

    public FeatureFlag(String key, boolean enabled) {
        this.key = key;
        this.enabled = enabled;
    }

    public void set(String nextName, String nextDescription, boolean on, UUID by) {
        name = nextName;
        description = nextDescription;
        enabled = on;
        updatedBy = by;
    }

    public void aim(boolean someOnly, UUID[] plans, UUID[] teams, int share) {
        targeted = someOnly;
        planIds = plans.clone();
        teamIds = teams.clone();
        percent = (short) share;
    }

    public String key() {
        return key;
    }
}
