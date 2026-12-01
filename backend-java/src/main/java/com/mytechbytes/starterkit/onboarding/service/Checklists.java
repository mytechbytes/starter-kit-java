package com.mytechbytes.starterkit.onboarding.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.service.PasskeyHolders;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.onboarding.dto.Checklist;
import com.mytechbytes.starterkit.onboarding.repository.ChecklistStore;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.security.service.FactorService;
import com.mytechbytes.starterkit.users.service.ProfileViews;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What is left to do after joining: a short list for a person, and one for a team. */
@Service
@Transactional
public class Checklists {

    private final ChecklistStore store;
    private final ProfileViews profiles;
    private final FactorService factors;
    private final PasskeyHolders passkeys;
    private final RoleService roles;
    private final FeatureFlags features;

    Checklists(ChecklistStore store, ProfileViews profiles, FactorService factors, PasskeyHolders passkeys,
            RoleService roles, FeatureFlags features) {
        this.store = store;
        this.profiles = profiles;
        this.factors = factors;
        this.passkeys = passkeys;
        this.roles = roles;
        this.features = features;
    }

    /** A person's own list. */
    public Checklist mine(UUID userId) {
        var steps = new ArrayList<Checklist.Step>();
        steps.add(new Checklist.Step("profile", profiles.of(userId).completion().percent() == 100));
        // Signing in takes more than a password or a code: two-step verification, or a passkey.
        steps.add(new Checklist.Step("protect", factors.status(userId).enabled() || passkeys.has(userId)));
        // A team is suggested to those who are in one, or can make one: nobody else can act on it.
        var inTeam = store.inSharedTeam(userId);
        if (inTeam || features.enabled(FeatureFlags.TEAM_CREATION)
                && roles.platformPermissions(userId).contains("own:teams.team.create")) {
            steps.add(new Checklist.Step("team", inTeam));
        }
        return new Checklist(steps, store.dismissed(userId, null));
    }

    /**
     * A team's list as one member sees it: the steps their permissions let them take. A personal or archived team has
     * none.
     */
    public Checklist team(UUID userId, UUID teamId) {
        var facts = store.team(teamId);
        if ((Boolean) facts[0] || (Boolean) facts[1]) {
            return new Checklist(List.of(), false);
        }
        var held = roles.teamPermissions(userId, teamId);
        var steps = new ArrayList<Checklist.Step>();
        if (held.contains("team:teams.team.update")) {
            steps.add(new Checklist.Step("describe", (Boolean) facts[2]));
            steps.add(new Checklist.Step("logo", (Boolean) facts[3]));
        }
        if (held.contains("team:members.member.invite") || held.contains("team:members.member.create")) {
            steps.add(new Checklist.Step("invite", (Boolean) facts[4] || (Boolean) facts[5]));
        }
        return new Checklist(steps, store.dismissed(userId, teamId));
    }

    /** Puts a list away for one person: their own where teamId is null. */
    public void dismiss(UUID userId, UUID teamId) {
        store.dismiss(userId, teamId);
    }
}
