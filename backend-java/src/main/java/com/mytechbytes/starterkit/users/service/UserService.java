package com.mytechbytes.starterkit.users.service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.id.Rows;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.files.service.FileService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountEdit;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.dto.Employment;
import com.mytechbytes.starterkit.users.dto.NewAccount;
import com.mytechbytes.starterkit.users.entity.User;
import com.mytechbytes.starterkit.users.entity.UserProfile;
import com.mytechbytes.starterkit.users.repository.UserProfileRepository;
import com.mytechbytes.starterkit.users.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Accounts and profiles. It checks no permission: callers decide who may. */
@Service
@Transactional
public class UserService {

    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final FileService files;
    private final AuditRecorder audit;
    private final Clock clock;

    UserService(UserRepository users, UserProfileRepository profiles, FileService files, AuditRecorder audit,
            Clock clock) {
        this.files = files;
        this.users = users;
        this.profiles = profiles;
        this.audit = audit;
        this.clock = clock;
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String cut(String value, int characters) {
        return value.codePointCount(0, value.length()) <= characters ? value
                : value.substring(0, value.offsetByCodePoints(0, characters));
    }

    private static void fill(UserProfile profile, NewAccount input) {
        var first = input.firstName() == null ? "" : input.firstName().strip();
        var last = input.lastName() == null ? "" : input.lastName().strip();
        var display = optional(input.displayName());
        if (display == null) {
            // Two long names make a longer one than lists have room for.
            display = cut((first + " " + last).strip(), 80).strip();
        }
        if (display.isEmpty() || display.codePointCount(0, display.length()) > 80) {
            throw new IllegalArgumentException("an account needs a name of at most 80 characters");
        }
        var country = optional(input.country());
        profile.names(first, last, display, optional(input.designation()), optional(input.company()),
                country == null ? null : country.toUpperCase());
    }

    private static AddressTaken taken(DataIntegrityViolationException failure) {
        var rule = Rows.brokenRule(failure).orElse("");
        if (rule.equals("users_email_key")) {
            return new AddressTaken(false);
        }
        if (rule.equals("users_phone_key")) {
            return new AddressTaken(true);
        }
        throw failure;
    }

    private void write() {
        try {
            users.flush();
        } catch (DataIntegrityViolationException e) {
            throw taken(e);
        }
    }

    private void record(String action, UUID id) {
        audit.record(AuditEntry.of(AuditEntry.Category.ACCOUNT, action, "user", id));
    }

    public Account create(NewAccount input) {
        if (input.status() != AccountStatus.PENDING && input.status() != AccountStatus.INVITED
                && input.status() != AccountStatus.ACTIVE) {
            throw new IllegalArgumentException("an account cannot start as " + input.status());
        }
        var now = clock.instant();
        var user = new User(Ids.next(), input.status().stored(), now);
        var email = optional(input.email());
        if (email != null) {
            email = EmailAddresses.normalize(email).orElseThrow(() -> new IllegalArgumentException("not an email address"));
            user.email(email, input.emailVerified() ? now : null);
        }
        user.phone(optional(input.phone()), now);
        var profile = new UserProfile(user.id(), input.timezone() == null ? "UTC" : input.timezone(),
                input.language() == null ? "en" : input.language());
        fill(profile, input);
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw taken(e);
        }
        profiles.save(profile);
        record("user.created", user.id());
        return account(user, profile);
    }

    /** Gives a pending account the names of a newer registration. */
    public void replaceDetails(UUID id, NewAccount input) {
        fill(profiles.findById(id).orElseThrow(), input);
    }

    private static Account account(User user, UserProfile profile) {
        return new Account(user.id(), user.email(), user.emailVerifiedAt(), user.phone(), AccountStatus.of(user.status()),
                profile.firstName(), profile.lastName(), profile.displayName(), profile.designation(),
                profile.avatarFileId(), user.lastActiveAt(), user.createdAt(), profile.timezone(), profile.language());
    }

    /** What a profile says of someone beyond what lists show. */
    @Transactional(readOnly = true)
    public Employment employment(UUID id) {
        var profile = profiles.findById(id).orElseThrow(ApiException::notFound);
        return new Employment(profile.company(), profile.country());
    }

    private Optional<Account> withProfile(Optional<User> user) {
        return user.filter(found -> !found.deleted())
                .map(found -> account(found, profiles.findById(found.id()).orElseThrow()));
    }

    @Transactional(readOnly = true)
    public Optional<Account> find(UUID id) {
        return withProfile(users.findById(id));
    }

    @Transactional(readOnly = true)
    public Optional<Account> findByEmail(String email) {
        return withProfile(users.findByEmail(email));
    }

    @Transactional(readOnly = true)
    public Optional<Account> findByPhone(String phone) {
        return withProfile(users.findByPhone(phone));
    }

    private Optional<User> living(UUID id) {
        return users.findById(id).filter(user -> !user.deleted());
    }

    /** Lets a pending account be used. False if it was not pending. */
    public boolean activate(UUID id) {
        var user = living(id).filter(found -> found.status().equals("pending"));
        user.ifPresent(found -> {
            found.status("active");
            record("user.activated", id);
        });
        return user.isPresent();
    }

    /** Notes that the account's address is the person's. False if the account uses another. */
    public boolean markEmailVerified(UUID id, String email) {
        var user = living(id).filter(found -> email.equalsIgnoreCase(found.email()));
        user.ifPresent(found -> {
            found.verified(clock.instant());
            record("user.email_verified", id);
        });
        return user.isPresent();
    }

    /** Gives an account without an address one it has shown to be its own. False if it has one by now. */
    public boolean attachVerifiedEmail(UUID id, String email) {
        var user = living(id).filter(found -> found.email() == null);
        user.ifPresent(found -> {
            found.email(email, clock.instant());
            write();
            record("user.email_added", id);
        });
        return user.isPresent();
    }

    public void removePhone(UUID id) {
        living(id).filter(user -> user.phone() != null).ifPresent(user -> {
            user.phone(null, null);
            record("user.phone_removed", id);
        });
    }

    /** Gives an account an address shown to be the person's. */
    public void changeEmail(UUID id, String email) {
        var user = living(id).orElseThrow(ApiException::notFound);
        user.email(email, clock.instant());
        write();
        record("user.email_changed", id);
    }

    /** Gives an account a mobile number shown to be the person's. */
    public void setPhone(UUID id, String phone) {
        var user = living(id).orElseThrow(ApiException::notFound);
        user.phone(phone, clock.instant());
        write();
        record("user.phone_changed", id);
    }

    /** Stops an active account being used, keeping everything in it. */
    public void deactivate(UUID id) {
        var user = living(id).filter(found -> found.status().equals("active")).orElseThrow(ApiException::notFound);
        user.status("deactivated");
        record("user.deactivated", id);
    }

    /** Deletes an account and removes what says who the person was. The record stays, for what refers to it. */
    public void erase(UUID id) {
        var user = living(id).orElseThrow(ApiException::notFound);
        var profile = profiles.lock(id).orElseThrow(ApiException::notFound);
        var picture = profile.avatarFileId();
        user.erase(clock.instant());
        profile.erase();
        write();
        if (picture != null) {
            files.delete(picture);
        }
        record("user.deleted", id);
    }

    /** Removes a registration that was never confirmed, so that its address's owner can use it. */
    public void discardPending(UUID id) {
        living(id).filter(user -> user.status().equals("pending")).ifPresent(user -> {
            user.erase(clock.instant());
            write();
            record("user.discarded", id);
        });
    }

    /** Changes an account's names, job title and company, as an administrator may. */
    public void edit(UUID id, AccountEdit edit) {
        var problems = new LinkedHashMap<String, Text>();
        var first = trimmed(problems, "firstName", edit.firstName());
        var last = trimmed(problems, "lastName", edit.lastName());
        var display = trimmed(problems, "name", edit.displayName());
        var job = trimmed(problems, "jobTitle", edit.designation());
        var company = trimmed(problems, "company", edit.company());
        if (display.isEmpty()) {
            problems.put("name", Text.of(Message.ENTER_DISPLAY_NAME));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        var profile = profiles.lock(id).orElseThrow(ApiException::notFound);
        profile.names(first, last, display, optional(job), optional(company), profile.country());
        record("user.edited", id);
    }

    private static String trimmed(Map<String, Text> problems, String name, String value) {
        var given = value == null ? "" : value.strip();
        if (given.codePointCount(0, given.length()) > 80) {
            problems.put(name, Text.of(Message.MAX_80));
        }
        return given;
    }

    /** Corrects the address of someone who has not yet taken up their account. False if the account is not waiting. */
    public boolean setInvitedEmail(UUID id, String email) {
        var address = EmailAddresses.normalize(email)
                .orElseThrow(() -> new IllegalArgumentException("not an email address"));
        var user = living(id).filter(found -> found.status().equals("invited"));
        user.ifPresent(found -> {
            found.email(address, null);
            write();
            record("user.email_changed", id);
        });
        return user.isPresent();
    }

    /**
     * Makes an invited account one in use, under the name its person gave: following the link has shown the address is
     * theirs. False if it was not waiting.
     */
    public boolean acceptInvitation(UUID id, String name) {
        var user = living(id).filter(found -> found.status().equals("invited"));
        user.ifPresent(found -> {
            found.status("active");
            found.verified(clock.instant());
            profiles.findById(id).orElseThrow().rename(name);
            record("user.invitation_accepted", id);
        });
        return user.isPresent();
    }

    /** Moves an account to a standing from one of those given. False if it stands elsewhere. */
    public boolean setStatus(UUID id, AccountStatus to, AccountStatus... from) {
        var action = switch (to) {
            case ACTIVE -> "user.activated";
            case SUSPENDED -> "user.suspended";
            case DEACTIVATED -> "user.deactivated";
            default -> throw new IllegalArgumentException("an account cannot be moved to " + to);
        };
        var user = living(id).filter(found -> java.util.Arrays.stream(from)
                .anyMatch(status -> status.stored().equals(found.status())));
        user.ifPresent(found -> {
            found.status(to.stored());
            record(action, id);
        });
        return user.isPresent();
    }

    /**
     * Deletes an account, keeping what it holds: nobody can use it or find it, and its address and number become free.
     */
    public void softDelete(UUID id) {
        living(id).orElseThrow(ApiException::notFound).delete(clock.instant());
        write();
        record("user.deleted", id);
    }

    /** An account deleted and not yet erased, held until the transaction ends. */
    public Optional<Account> lockDeleted(UUID id) {
        return users.lock(id).filter(User::recoverable)
                .map(user -> account(user, profiles.findById(id).orElseThrow()));
    }

    /** Brings a deleted account back with a standing. */
    public void restore(UUID id, AccountStatus status) {
        var user = users.lock(id).filter(User::recoverable).orElseThrow(ApiException::notFound);
        user.restore(status.stored());
        write();
        record("user.restored", id);
    }

    /** Removes for good what says whose a deleted account was. The record stays, for what refers to it. */
    public void eraseDeleted(UUID id) {
        var user = users.lock(id).filter(User::recoverable).orElseThrow(ApiException::notFound);
        var profile = profiles.lock(id).orElseThrow(ApiException::notFound);
        var picture = profile.avatarFileId();
        user.erase(clock.instant());
        profile.erase();
        write();
        if (picture != null) {
            files.delete(picture);
        }
        record("user.erased", id);
    }

    public void touchActive(UUID id) {
        living(id).ifPresent(user -> user.active(clock.instant()));
    }
}
