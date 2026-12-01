package com.mytechbytes.starterkit.rbac.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/** A permission the program checks. Migrations add them; the program never does. */
@Entity
@Immutable
@Table(name = "permissions")
public class PermissionEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String module;

    @Column(nullable = false)
    private String resource;

    @Column(nullable = false)
    private String action;

    @Column(nullable = false)
    private String scope;

    @Column(nullable = false)
    private String label;

    protected PermissionEntity() {
    }

    /** The form addresses declare, such as "platform:users.user.read". */
    public String name() {
        return scope + ":" + module + "." + resource + "." + action;
    }

    public String module() {
        return module;
    }

    public String resource() {
        return resource;
    }

    public String action() {
        return action;
    }

    public String label() {
        return label;
    }
}
