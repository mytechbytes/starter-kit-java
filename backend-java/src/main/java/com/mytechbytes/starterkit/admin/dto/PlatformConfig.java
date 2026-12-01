package com.mytechbytes.starterkit.admin.dto;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.users.dto.ProfileField;

/** Every setting of the installation. It is sent and saved whole. */
public record PlatformConfig(String workspaceName, String supportEmail, String timezone, String language,
        boolean allowRegistration, boolean requireEmailVerification, boolean createPersonalTeam,
        List<String> requiredFields, int sessionTimeoutMinutes, String teamDirectAdd, UUID defaultPlatformRoleId,
        UUID defaultTeamRoleId, UUID formerOwnerRoleId, String termsVersion, String privacyVersion,
        List<ProfileField> profileFields) {
}
