package com.mytechbytes.starterkit.rbac.service;

import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.repository.RoleAnnouncementRepository;
import com.mytechbytes.starterkit.rbac.repository.RoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells people that what their role may do was changed. A shared role may be held by very many, so the change only
 * notes that they are to be told; the worker then tells them a page at a time.
 */
@Service
public class RoleNews {

    /** How many people one transaction tells. */
    static final int AT_A_TIME = 200;

    private final RoleAnnouncementRepository announcements;
    private final RoleRepository roles;
    private final Notifier notifier;
    private final TransactionTemplate transaction;

    RoleNews(RoleAnnouncementRepository announcements, RoleRepository roles, Notifier notifier,
            TransactionTemplate transaction) {
        this.announcements = announcements;
        this.roles = roles;
        this.notifier = notifier;
        this.transaction = transaction;
    }

    /** Tells everyone still to be told. What it does not finish waits for the next call. */
    public void send() {
        while (Boolean.TRUE.equals(transaction.execute(status -> page()))) {
            // until nothing waits
        }
    }

    /** Tells the next holders of one role; false when nothing waits. */
    private boolean page() {
        var waiting = announcements.claim().orElse(null);
        if (waiting == null) {
            return false;
        }
        var role = roles.findById(waiting.roleId()).orElseThrow();
        UUID last = null;
        int found;
        if (role.scope().equals("platform")) {
            var holders = announcements.platformHolders(role.id(), waiting.afterId(), AT_A_TIME);
            found = holders.size();
            for (var holder : holders) {
                last = holder;
                if (!holder.equals(waiting.editorId())) {
                    notifier.notify(Event.PLATFORM_PERMISSIONS_CHANGED, holder, Map.of("Role", role.name()),
                            "/profile?tab=access");
                }
            }
        } else {
            var holders = announcements.teamHolders(role.id(), waiting.afterId(), AT_A_TIME);
            found = holders.size();
            for (var holder : holders) {
                last = (UUID) holder[0];
                var user = (UUID) holder[1];
                var team = (UUID) holder[2];
                if (!user.equals(waiting.editorId())) {
                    notifier.notify(Event.TEAM_PERMISSIONS_CHANGED, user,
                            Map.of("Role", role.name(), "Team", (String) holder[3]), "/teams/" + team, team);
                }
            }
        }
        if (found < AT_A_TIME) {
            announcements.delete(waiting);
        } else {
            waiting.told(last);
        }
        return true;
    }
}
