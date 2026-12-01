package com.mytechbytes.starterkit.rbac.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "roles")
public class Role {

    @Id
    private UUID id;

    @Column(name = "key")
    private String key;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String scope;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(nullable = false)
    private String description = "";

    protected Role() {
    }

    /** A role of one team's own. */
    public static Role ofTeam(UUID id, UUID teamId, String name, String description) {
        var role = new Role();
        role.id = id;
        role.scope = "team";
        role.teamId = teamId;
        role.describe(name, description);
        return role;
    }

    /** A role of the installation: held in the platform, or offered to every team. */
    public static Role shared(UUID id, String scope, String name, String description) {
        var role = new Role();
        role.id = id;
        role.scope = scope;
        role.describe(name, description);
        return role;
    }

    public void describe(String nextName, String nextDescription) {
        name = nextName;
        description = nextDescription;
    }

    public UUID id() {
        return id;
    }

    public String key() {
        return key;
    }

    public String name() {
        return name;
    }

    public String scope() {
        return scope;
    }
}
