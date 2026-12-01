package com.mytechbytes.starterkit.command;

import com.mytechbytes.starterkit.common.modules.SampleRecords;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.service.Passwords;
import com.mytechbytes.starterkit.rbac.dto.RoleView;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.service.TeamService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.dto.NewAccount;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Makes the accounts and teams of resources/sample/data.yaml that are missing, all of them or none. Existing ones are
 * left as they are. Never on a real installation: the password is shared.
 */
@Component
public class SampleData {

    private final UserService users;
    private final Passwords passwords;
    private final RoleService roles;
    private final TeamService teams;
    private final TransactionTemplate transaction;

    private final List<SampleRecords> samples;

    SampleData(UserService users, Passwords passwords, RoleService roles, TeamService teams,
            TransactionTemplate transaction, List<SampleRecords> samples) {
        this.samples = samples;
        this.users = users;
        this.passwords = passwords;
        this.roles = roles;
        this.teams = teams;
        this.transaction = transaction;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> file() {
        try (var in = new ClassPathResource("sample/data.yaml").getInputStream()) {
            return new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private UUID roleCalled(String key) {
        return roles.byKey(key).map(RoleView::id)
                .orElseThrow(() -> new IllegalStateException("there is no role " + key));
    }

    /** Returns the addresses of the accounts it made. */
    @SuppressWarnings("unchecked")
    public List<String> seed(String password) {
        var data = file();
        return transaction.execute(status -> {
            var made = new ArrayList<String>();
            var ids = new java.util.HashMap<String, UUID>();
            for (var sample : (List<Map<String, String>>) data.get("users")) {
                var email = sample.get("email");
                var existing = users.findByEmail(email);
                if (existing.isPresent()) {
                    ids.put(email, existing.get().id());
                    continue;
                }
                Account account = users.create(new NewAccount(email, true, AccountStatus.ACTIVE, sample.get("firstName"),
                        sample.get("lastName"), "", sample.get("jobTitle"), "", "", "", null, null));
                passwords.set(account.id(), password);
                roles.assignPlatformRole(account.id(), roleCalled(sample.get("role")), null);
                teams.create(account.displayName() + "'s team", account.id(), true);
                ids.put(email, account.id());
                made.add(email);
            }
            for (var sample : (List<Map<String, Object>>) data.get("teams")) {
                var owner = ids.get((String) sample.get("owner"));
                var name = (String) sample.get("name");
                var team = teams.findByOwnerAndName(owner, name)
                        .orElseGet(() -> teams.create(name, owner, false));
                ((Map<String, String>) sample.getOrDefault("members", Map.of())).forEach((email, role) -> {
                    // A membership of any standing is left as it is.
                    if (!teams.hasMembership(team, ids.get(email))) {
                        teams.addMember(team, ids.get(email), roleCalled(role), owner);
                    }
                });
            }
            // Plans, and the first sample team on one, recorded as done by the first sample account. A team renamed
            // or put away since is left as it is.
            var first = (Map<String, Object>) ((List<Map<String, Object>>) data.get("teams")).getFirst();
            var administrator = ((List<Map<String, String>>) data.get("users")).getFirst().get("email");
            teams.findByOwnerAndName(ids.get((String) first.get("owner")), (String) first.get("name"))
                    .ifPresent(team -> samples.forEach(sample -> sample.add(ids.get(administrator), team)));
            return made;
        });
    }
}
