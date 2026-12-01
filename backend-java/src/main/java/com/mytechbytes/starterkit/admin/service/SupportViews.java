package com.mytechbytes.starterkit.admin.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.service.Confirmation;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.security.dto.SessionTokens;
import com.mytechbytes.starterkit.security.service.SupportSessions;
import com.mytechbytes.starterkit.security.service.Supporters;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Seeing the application as another person does, to help them. */
@Service
public class SupportViews implements Supporters {

    private static final String IMPERSONATE = "platform:users.user.impersonate";
    private static final int MIN_REASON = 5;
    private static final int MAX_REASON = 300;

    private final UserService users;
    private final RoleService roles;
    private final Confirmation confirmation;
    private final SupportSessions sessions;
    private final Notifier notifier;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;

    SupportViews(UserService users, RoleService roles, Confirmation confirmation, SupportSessions sessions,
            Notifier notifier, AuditRecorder audit, TransactionTemplate transaction) {
        this.users = users;
        this.roles = roles;
        this.confirmation = confirmation;
        this.sessions = sessions;
        this.notifier = notifier;
        this.audit = audit;
        this.transaction = transaction;
    }

    /**
     * Why someone may not view an account; nothing if they may. Nobody views one that could do more than they can, nor
     * one that can view others: that would be a way to borrow it.
     */
    private Optional<Message> refusal(UUID viewerId, UUID userId) {
        var held = Set.copyOf(roles.platformPermissions(viewerId));
        if (!held.contains(IMPERSONATE)) {
            return Optional.of(Message.MAY_NOT_VIEW);
        }
        var account = users.find(userId);
        if (account.isEmpty()) {
            return Optional.of(Message.NO_SUCH_ACCOUNT);
        }
        if (userId.equals(viewerId)) {
            return Optional.of(Message.OWN_ACCOUNT);
        }
        List<String> theirs = roles.heldBy(userId);
        if (!theirs.stream().allMatch(p -> !p.startsWith("platform:") || held.contains(p))) {
            return Optional.of(Message.VIEW_MORE_THAN_YOU);
        }
        if (theirs.contains(IMPERSONATE)) {
            return Optional.of(Message.VIEWERS_NOT_VIEWED);
        }
        return account.get().status() == AccountStatus.ACTIVE ? Optional.empty()
                : Optional.of(Message.ONLY_ACTIVE_VIEWED);
    }

    /** Whether the caller may view an account. It only decides what screens offer; starting a view asks again. */
    boolean viewable(UUID userId) {
        return Principal.current().filter(p -> refusal(p.userId(), userId).isEmpty()).isPresent();
    }

    /** Asked again at every request made while viewing, so that a view ends as soon as it no longer holds. */
    @Override
    public boolean mayView(UUID viewerId, UUID userId) {
        return transaction.execute(status -> users.find(viewerId)
                .filter(viewer -> viewer.status() == AccountStatus.ACTIVE).isPresent()
                && refusal(viewerId, userId).isEmpty());
    }

    /**
     * Starts a view of an account. The caller shows again who they are and says why; the person is told, and it is
     * recorded.
     */
    public SessionTokens view(UUID userId, String reason, String currentPassword) {
        var why = reason == null ? "" : String.join(" ", reason.strip().split("\\s+"));
        var length = why.codePointCount(0, why.length());
        if (length < MIN_REASON || length > MAX_REASON) {
            throw ApiException.invalid(Map.of("reason", Message.SAY_WHY), Message.SAY_WHY);
        }
        confirmation.require(currentPassword);
        var viewerId = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        return transaction.execute(status -> {
            roles.holdAccess();
            if (!roles.platformPermissions(viewerId).contains(IMPERSONATE)) {
                throw ApiException.forbidden();
            }
            users.find(userId).orElseThrow(ApiException::notFound);
            refusal(viewerId, userId).ifPresent(message -> {
                throw ApiException.of(ErrorCode.FORBIDDEN, message);
            });
            var viewer = users.find(viewerId).map(Account::displayName).orElseThrow();
            var tokens = sessions.start(userId);
            audit.record(new AuditEntry(AuditEntry.Category.ADMIN, "support.started", "user", userId, null,
                    Map.of("reason", why)));
            notifier.notify(Event.SUPPORT_VIEWED, userId, Map.of("Viewer", viewer, "Reason", why),
                    "/settings/security");
            return tokens;
        });
    }
}
