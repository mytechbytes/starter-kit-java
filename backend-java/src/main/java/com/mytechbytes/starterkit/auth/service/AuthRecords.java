package com.mytechbytes.starterkit.auth.service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntSupplier;

import com.mytechbytes.starterkit.auth.repository.CodeRecordRepository;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.auth.repository.PasswordResetRepository;
import com.mytechbytes.starterkit.auth.repository.PlatformInvitationRepository;
import com.mytechbytes.starterkit.common.retention.Prunable;
import org.springframework.stereotype.Component;

/** How long the records of codes and emailed links are kept. */
@Component
class AuthRecords implements Prunable {

    private static final Duration KEPT = Duration.ofDays(30);

    private final CodeRecordRepository codes;
    private final EmailLinkRepository links;
    private final PasswordResetRepository resets;
    private final PlatformInvitationRepository invitations;

    AuthRecords(CodeRecordRepository codes, EmailLinkRepository links, PasswordResetRepository resets,
            PlatformInvitationRepository invitations) {
        this.codes = codes;
        this.links = links;
        this.resets = resets;
        this.invitations = invitations;
    }

    @Override
    public Map<String, IntSupplier> expired(Instant now) {
        var before = now.minus(KEPT);
        var out = new LinkedHashMap<String, IntSupplier>();
        out.put("codes", () -> codes.removeOlder(before));
        // Those that ran out, used or not.
        out.put("email links", () -> links.removeExpired(before));
        out.put("password links", () -> resets.removeExpired(before));
        out.put("invitations to the application", () -> invitations.removeExpired(before));
        return out;
    }
}
