package com.mytechbytes.starterkit.auth.service;

import java.util.Map;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.auth.repository.ConsentRepository;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.dto.Membership;
import com.mytechbytes.starterkit.teams.service.TeamService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.dto.NewAccount;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Making a new person's account and what they start with. Always part of a larger change. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class Onboarding {

    private final UserService users;
    private final RoleService roles;
    private final TeamService teams;
    private final PlatformSettings platform;
    private final ConsentRepository consents;
    private final Translator translator;
    private final Outbound outbound;

    Onboarding(UserService users, RoleService roles, TeamService teams, PlatformSettings platform,
            ConsentRepository consents, Translator translator, Outbound outbound) {
        this.users = users;
        this.roles = roles;
        this.teams = teams;
        this.platform = platform;
        this.consents = consents;
        this.translator = translator;
        this.outbound = outbound;
    }

    /** Makes an account with its role and consents, and its own team if it can be used at once. */
    Account create(String email, boolean emailVerified, AccountStatus status, String phone,
            com.mytechbytes.starterkit.auth.dto.Details details) {
        // A new person starts with the installation's time zone and language; someone joining keeps reading in the
        // language they joined in.
        var accepted = RequestInfo.current().map(RequestInfo::accepts).orElse(null);
        var language = accepted == null || accepted.isEmpty() ? platform.language() : translator.choose(accepted);
        var account = users.create(new NewAccount(email, emailVerified, status, details.firstName(),
                details.lastName(), "", details.jobTitle(), details.company(), details.country(), phone,
                platform.timezone(), language));
        return Acting.as(account.id(), () -> {
            roles.assignPlatformRole(account.id(), platform.defaultPlatformRole(), null);
            consent(account);
            if (account.status() == AccountStatus.ACTIVE) {
                welcome(account);
            }
            return account;
        });
    }

    void consent(Account account) {
        var ip = RequestInfo.current().map(request -> request.address() == null ? null
                : request.address().getHostAddress()).orElse(null);
        consents.add(Ids.next(), account.id(), "terms", platform.termsVersion(), ip);
        consents.add(Ids.next(), account.id(), "privacy", platform.privacyVersion(), ip);
    }

    /** Lets a pending account be used. */
    Account activate(Account account) {
        users.activate(account.id());
        var active = users.find(account.id()).orElseThrow();
        welcome(active);
        return active;
    }

    /** Greets a new person and gives them the team of their own the installation wants them to have. */
    void welcome(Account account) {
        outbound.tell(account.id(), Event.WELCOME, Map.of(), "/profile");
        if (platform.createPersonalTeam()
                && teams.membershipsOf(account.id()).stream().noneMatch(Membership::personal)) {
            teams.createPersonal(account.displayName(), account.id());
        }
    }
}
