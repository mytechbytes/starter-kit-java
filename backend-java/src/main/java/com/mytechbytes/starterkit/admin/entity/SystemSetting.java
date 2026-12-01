package com.mytechbytes.starterkit.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/** A choice of the installation. Its value is JSON. */
@Entity
@Immutable
@Table(name = "system_settings")
public class SystemSetting {

    @Id
    @Column(name = "key")
    private String key;

    protected SystemSetting() {
    }

    public String key() {
        return key;
    }
}
