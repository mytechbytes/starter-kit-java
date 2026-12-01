package com.mytechbytes.starterkit.audit.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

/**
 * What a recorded action was, in words, for the screens to translate: the core's, and each module's, which says its own
 * with {@link RecordedActions}. What is not here is not shown to people.
 */
@Component
public class ActivityWords {

    private static final Map<String, String> SAID = Map.ofEntries(
            Map.entry("user.created", "created this account"),
            Map.entry("user.activated", "activated this account"),
            Map.entry("user.email_verified", "confirmed their email"),
            Map.entry("user.email_added", "added an email address"),
            Map.entry("user.email_changed", "changed their email"),
            Map.entry("user.phone_changed", "changed their mobile number"),
            Map.entry("user.phone_removed", "removed their mobile number"),
            Map.entry("profile.updated", "updated this profile"),
            Map.entry("profile.picture_changed", "changed their picture"),
            Map.entry("profile.picture_removed", "removed their picture"),
            Map.entry("session.started", "signed in"),
            Map.entry("sessions.ended", "ended every sign-in"),
            Map.entry("session.revoked", "signed a device out"),
            Map.entry("session.reuse_detected", "had a session ended, as its token was used twice"),
            Map.entry("email.change_requested", "asked to change their email"),
            Map.entry("password.changed", "changed their password"),
            Map.entry("mfa.recovery_used", "used a recovery code"),
            Map.entry("user.deactivated", "deactivated their account"),
            Map.entry("password.set", "set a password"),
            Map.entry("password.reset", "reset their password"),
            Map.entry("passkey.added", "added a passkey"),
            Map.entry("passkey.removed", "removed a passkey"),
            Map.entry("passkey.refused_as_copied", "had a passkey refused as a possible copy"),
            Map.entry("identity.connected", "connected a sign-in provider"),
            Map.entry("identity.disconnected", "disconnected a sign-in provider"),
            Map.entry("mfa.enabled", "turned on two-step verification"),
            Map.entry("mfa.disabled", "turned off two-step verification"),
            Map.entry("mfa.recovery_codes", "made new recovery codes"),
            Map.entry("team.created", "created a team"),
            Map.entry("team.member_added", "added a team member"),
            Map.entry("team.deleted", "deleted a team"),
            Map.entry("team.updated", "changed a team"),
            Map.entry("team.archived", "archived a team"),
            Map.entry("team.restored", "restored a team"),
            Map.entry("team.ownership_transferred", "handed a team to a new owner"),
            Map.entry("team.logo_changed", "changed a team\u2019s logo"),
            Map.entry("team.logo_removed", "removed a team\u2019s logo"),
            Map.entry("team.member_invited", "invited someone to a team"),
            Map.entry("team.invitation_resent", "sent a team invitation again"),
            Map.entry("team.invitation_cancelled", "cancelled a team invitation"),
            Map.entry("team.invitation_accepted", "accepted a team invitation"),
            Map.entry("team.member_role_changed", "changed a member\u2019s team role"),
            Map.entry("team.member_suspended", "suspended a team member"),
            Map.entry("team.member_reactivated", "reactivated a team member"),
            Map.entry("team.member_removed", "removed a team member"),
            Map.entry("team.member_left", "left a team"),
            Map.entry("team.role_created", "added a team role"),
            Map.entry("team.role_updated", "changed a team role"),
            Map.entry("team.role_deleted", "deleted a team role"),
            Map.entry("user.edited", "edited an account"),
            Map.entry("user.suspended", "suspended an account"),
            Map.entry("user.invitation_accepted", "took up their invitation"),
            Map.entry("user.invited", "invited someone"),
            Map.entry("user.signed_out", "signed someone out everywhere"),
            Map.entry("user.two_step_turned_off", "turned off someone's two-step verification"),
            Map.entry("user.recovery_started", "started getting someone back into their account"),
            Map.entry("account.recovered", "got back into their account"),
            Map.entry("user.password_reset_sent", "sent a password reset link"),
            Map.entry("user.role_changed", "changed someone's role"),
            Map.entry("user.made_administrator", "made this account an administrator"),
            Map.entry("audit.exported", "exported the audit log"),
            Map.entry("feature.added", "added a feature flag"),
            Map.entry("feature.changed", "changed a feature flag"),
            Map.entry("feature.switched_on", "switched a feature on"),
            Map.entry("feature.switched_off", "switched a feature off"),
            Map.entry("feature.removed", "removed a feature flag"),
            Map.entry("language.added", "added a language"),
            Map.entry("language.changed", "changed a language"),
            Map.entry("translation.changed", "changed wording"),
            Map.entry("translation.reset", "reset wording"),
            Map.entry("role.created", "added a role"),
            Map.entry("role.updated", "changed a role"),
            Map.entry("role.permissions_changed", "changed what a role may do"),
            Map.entry("role.deleted", "deleted a role"),
            Map.entry("settings.changed", "changed the platform settings"),
            Map.entry("team.recovered", "brought a deleted team back"),
            Map.entry("support.started", "began viewing the application as someone"),
            Map.entry("support.ended", "stopped viewing the application as someone"),
            Map.entry("user.restored", "restored a deleted account"),
            Map.entry("user.erased", "erased a deleted account"));

    private final Map<String, String> said = new HashMap<>(SAID);

    ActivityWords(List<RecordedActions> modules) {
        modules.forEach(module -> said.putAll(module.said()));
    }

    public Optional<String> of(String action) {
        return Optional.ofNullable(said.get(action));
    }
}
