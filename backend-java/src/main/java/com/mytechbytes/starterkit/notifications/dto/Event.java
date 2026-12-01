package com.mytechbytes.starterkit.notifications.dto;

/** The core's reasons to tell someone something. Each is described in resources/notifications/events.yaml. */
public enum Event implements Reason {
    WELCOME("account.welcome"),
    VERIFY_REGISTRATION("auth.verify_registration"),
    CONFIRM_EMAIL("auth.confirm_email"),
    RESET_PASSWORD("auth.reset_password"),
    ACCOUNT_EXISTS("auth.account_exists"),
    SIGN_IN_CODE("auth.sign_in_code"),
    PASSWORD_CHANGED("auth.password_changed"),
    IDENTITY_CONNECTED("auth.identity_connected"),
    EMAIL_CHANGED("auth.email_changed"),
    PHONE_CHANGED("auth.phone_changed"),
    PHONE_REMOVED("auth.phone_removed"),
    IDENTITY_REMOVED("auth.identity_removed"),
    PASSKEY_ADDED("auth.passkey_added"),
    PASSKEY_REMOVED("auth.passkey_removed"),
    TWO_STEP_ON("auth.two_step_on"),
    TWO_STEP_OFF("auth.two_step_off"),
    TEAM_INVITATION("team.invitation"),
    TEAM_INVITATION_RECEIVED("team.invitation_received"),
    TEAM_INVITATION_ACCEPTED("team.invitation_accepted"),
    TEAM_MEMBER_ADDED("team.member_added"),
    TEAM_MEMBER_REMOVED("team.member_removed"),
    TEAM_MEMBER_SUSPENDED("team.member_suspended"),
    TEAM_MEMBER_REACTIVATED("team.member_reactivated"),
    TEAM_ROLE_CHANGED("team.role_changed"),
    TEAM_PERMISSIONS_CHANGED("team.permissions_changed"),
    TEAM_OWNERSHIP("team.ownership"),
    NEW_SIGN_IN("security.new_sign_in"),
    SESSION_REUSED("security.session_reused"),
    ACCOUNT_INVITATION("account.invitation"),
    ACCOUNT_RECOVERY("account.recovery"),
    ACCOUNT_DISABLED("security.account_disabled"),
    ACCOUNT_ENABLED("security.account_enabled"),
    PLATFORM_ROLE_CHANGED("security.platform_role_changed"),
    PLATFORM_PERMISSIONS_CHANGED("security.platform_permissions_changed"),
    SECOND_STEP_REMOVED("security.two_step_removed"),
    RECOVERY_STARTED("security.recovery_started"),
    TEAM_ADMINISTERED("admin.team_changed"),
    SUPPORT_VIEWED("security.support_viewed");

    private final String key;

    Event(String key) {
        this.key = key;
    }

    @Override
    public String key() {
        return key;
    }
}
