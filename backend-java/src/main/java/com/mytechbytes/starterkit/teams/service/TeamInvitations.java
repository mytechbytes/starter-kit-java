package com.mytechbytes.starterkit.teams.service;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.dto.TeamRole;
import com.mytechbytes.starterkit.rbac.service.Authorizer;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.dto.InvitationResponse;
import com.mytechbytes.starterkit.teams.dto.Offer;
import com.mytechbytes.starterkit.teams.dto.PeopleQuery;
import com.mytechbytes.starterkit.teams.entity.Team;
import com.mytechbytes.starterkit.teams.entity.TeamInvitation;
import com.mytechbytes.starterkit.teams.entity.TeamMember;
import com.mytechbytes.starterkit.teams.repository.TeamInvitationRepository;
import com.mytechbytes.starterkit.teams.repository.TeamLists;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Invitations to join a team, answered through a link sent by email or from within the application. */
@Service
public class TeamInvitations {

    private static final String INVITE = "team:members.member.invite";
    /** The least time between two sendings of one invitation. */
    private static final Duration RESEND_WAIT = Duration.ofMinutes(1);
    private static final RateLimit BY_SENDER = new RateLimit("invite_sender", 50, Duration.ofHours(1));
    private static final RateLimit TO_ADDRESS = new RateLimit("invite_address", 6, Duration.ofHours(24));
    private static final RateLimit LINKS = new RateLimit("invitation_ip", 60, Duration.ofMinutes(15));

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final TeamInvitationRepository invitations;
    private final TeamLists lists;
    private final TeamChanges changes;
    private final RoleService roles;
    private final Authorizer authorizer;
    private final UserService users;
    private final Notifier notifier;
    private final Translator translator;
    private final RateLimiter limiter;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final String origin;

    TeamInvitations(TeamRepository teams, TeamMemberRepository members, TeamInvitationRepository invitations,
            TeamLists lists, TeamChanges changes, RoleService roles, Authorizer authorizer, UserService users,
            Notifier notifier, Translator translator, RateLimiter limiter, TransactionTemplate transaction,
            Clock clock, Settings settings) {
        this.teams = teams;
        this.members = members;
        this.invitations = invitations;
        this.lists = lists;
        this.changes = changes;
        this.roles = roles;
        this.authorizer = authorizer;
        this.users = users;
        this.notifier = notifier;
        this.translator = translator;
        this.limiter = limiter;
        this.transaction = transaction;
        this.clock = clock;
        this.origin = settings.appOrigin();
    }

    private static InvitationResponse response(Object[] row) {
        return new InvitationResponse((UUID) row[0], (String) row[1], (UUID) row[2], (String) row[3], (String) row[4],
                (String) row[5], NativePage.moment(row[6]), ((Number) row[7]).intValue(), NativePage.moment(row[8]),
                NativePage.moment(row[9]), NativePage.moment(row[10]));
    }

    /** A team's invitations, answered ones included. The address has asked whether the caller may. */
    @Transactional(readOnly = true)
    public ListPage<InvitationResponse> list(UUID teamId, PeopleQuery query) {
        var page = query.page();
        var found = lists.invitations(teamId, null, query.search(), query.status(), query.roleId(), page.sort(),
                page.descending(), page.pageSize(), (page.page() - 1) * page.pageSize());
        return ListPage.of(found.rows().stream().map(TeamInvitations::response).toList(), found.total(), page);
    }

    @Transactional(readOnly = true)
    public InvitationResponse one(UUID teamId, UUID invitationId) {
        var found = lists.invitations(teamId, invitationId, "", "", null, "createdAt", true, 1, 0);
        if (found.rows().isEmpty()) {
            throw ApiException.notFound();
        }
        return response(found.rows().getFirst());
    }

    /** Whether the address an invitation went to has an account its owner can sign in to. */
    @Transactional(readOnly = true)
    public boolean hasAccount(String email) {
        return users.findByEmail(email).filter(a -> a.status() != AccountStatus.PENDING).isPresent();
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private static ApiException field(String name, Message message) {
        return ApiException.invalid(Map.of(name, message), message);
    }

    /** Refuses an address whose account is in the team. */
    private void notYetMember(UUID teamId, String email) {
        var member = users.findByEmail(email).flatMap(a -> members.ofUser(teamId, a.id()));
        if (member.isEmpty() || member.get().status().equals(TeamMember.REMOVED)) {
            return;
        }
        throw conflict(member.get().status().equals(TeamMember.SUSPENDED) ? Message.SUSPENDED_MEMBER
                : Message.ALREADY_IN_TEAM);
    }

    /** Keeps invitations from being used to fill someone's inbox. */
    private void maySend(UUID sender, String email) {
        limiter.hit(BY_SENDER, sender.toString());
        // Hashed, which keeps the address out of the names in the cache.
        limiter.hit(TO_ADDRESS, HexFormat.of().formatHex(Tokens.hash(email)));
    }

    private void send(TeamChanges.Acting acting, TeamInvitation invitation, TeamRole role, String token, int days) {
        var sender = users.find(acting.userId()).orElseThrow(ApiException::unauthorized);
        var language = translator.choose(RequestInfo.current().map(RequestInfo::accepts).orElse(null));
        notifier.send(Channel.EMAIL, invitation.email(), null, Event.TEAM_INVITATION, Map.of(
                "Inviter", sender.displayName(), "Team", acting.team().name(), "Role", role.name(),
                "Days", String.valueOf(days), "Link", origin + "/team-invitation#token=" + token),
                invitation.expiresAt(), language);
        // Someone who has shown the address is theirs also finds the invitation in the application.
        users.findByEmail(invitation.email())
                .filter(a -> a.status() == AccountStatus.ACTIVE && a.emailVerifiedAt() != null)
                .ifPresent(invitee -> changes.tell(invitee.id(), Event.TEAM_INVITATION_RECEIVED, acting.team(),
                        "/settings/teams", Map.of("Inviter", sender.displayName(), "Role", role.name())));
    }

    /**
     * Sends someone a link by which they can join. Whether the address has an account makes no difference here. No role
     * is the team's default, and 0 days its usual time.
     */
    public UUID invite(UUID teamId, String email, UUID roleId, int days) {
        var address = EmailAddresses.normalize(email).orElseThrow(() -> field("email", Message.ENTER_VALID_EMAIL))
                .toLowerCase(Locale.ROOT);
        if (days < 0 || days > TeamChanges.MAX_INVITATION_DAYS) {
            throw field("expiresInDays", Message.INVITATION_DAYS);
        }
        var id = Ids.next();
        return changes.change(teamId, INVITE, acting -> {
            if (acting.team().personal()) {
                throw conflict(Message.PERSONAL_FOR_ONE);
            }
            var role = changes.assignable(acting, roleId != null ? roleId : changes.defaultRole(acting.team()));
            notYetMember(teamId, address);
            var now = clock.instant();
            var pending = invitations.pending(teamId, address);
            if (pending.isPresent()) {
                if (pending.get().open(now)) {
                    throw conflict(Message.ALREADY_INVITED);
                }
                // It ran out. A new one takes its place.
                pending.get().answer("cancelled", now);
                invitations.flush();
            }
            changes.seat(teamId, "", true);
            maySend(acting.userId(), address);
            var lasts = days == 0 ? TeamChanges.invitationDays(acting.team()) : days;
            var token = Tokens.next();
            var invitation = invitations.saveAndFlush(new TeamInvitation(id, teamId, address, role.id(),
                    Tokens.hash(token), acting.userId(), now.plus(Duration.ofDays(lasts)), now));
            changes.record("team.member_invited", teamId, "invitation", id, Map.of("roleId", role.id().toString()));
            send(acting, invitation, role, token, lasts);
            return id;
        });
    }

    /** An invitation of the team still to be answered, expired ones included. */
    private TeamInvitation pending(UUID teamId, UUID invitationId) {
        var invitation = invitations.findById(invitationId).filter(i -> i.teamId().equals(teamId))
                .orElseThrow(ApiException::notFound);
        if (!invitation.status().equals(TeamInvitation.PENDING)) {
            throw conflict(Message.INVITATION_ANSWERED);
        }
        return invitation;
    }

    /** Sends a pending or expired invitation again with a new link, which replaces the old one. */
    public void resend(UUID teamId, UUID invitationId) {
        changes.change(teamId, INVITE, acting -> {
            var invitation = pending(teamId, invitationId);
            // Sending it again is giving the role, so it asks the same of the sender as inviting does.
            TeamRole role;
            try {
                role = changes.assignable(acting, invitation.roleId());
            } catch (ApiException refusal) {
                throw ApiException.of(ErrorCode.FORBIDDEN, refusal.text().message());
            }
            notYetMember(teamId, invitation.email());
            var now = clock.instant();
            var wait = RESEND_WAIT.minus(Duration.between(invitation.lastSentAt(), now));
            if (wait.isPositive()) {
                throw ApiException.tooMany(wait);
            }
            // One that ran out holds no seat any more, so sending it again asks for one.
            if (!invitation.open(now)) {
                changes.seat(teamId, "", true);
            }
            maySend(acting.userId(), invitation.email());
            var token = Tokens.next();
            var days = TeamChanges.invitationDays(acting.team());
            invitation.renew(Tokens.hash(token), acting.userId(), now.plus(Duration.ofDays(days)), now);
            invitations.flush();
            changes.record("team.invitation_resent", teamId, "invitation", invitationId, Map.of());
            send(acting, invitation, role, token, days);
            return null;
        });
    }

    /** Withdraws an invitation. Its link stops working. */
    public void cancel(UUID teamId, UUID invitationId) {
        changes.change(teamId, INVITE, acting -> {
            pending(teamId, invitationId).answer("cancelled", clock.instant());
            changes.record("team.invitation_cancelled", teamId, "invitation", invitationId, Map.of());
            return null;
        });
    }

    private static ApiException spent() {
        return ApiException.of(ErrorCode.LINK_EXPIRED, Message.INVITATION_SPENT);
    }

    /**
     * What an invitation offers, if it can still be accepted: pending and in time, to a team in use, from someone who
     * may still invite to that role. Otherwise a person removed or demoted could be let back in, or let others in, by a
     * link sent while they could.
     */
    private java.util.Optional<Offer> stands(TeamInvitation invitation, Team team) {
        if (!invitation.open(clock.instant()) || team.archivedAt() != null || invitation.roleId() == null
                || invitation.invitedBy() == null) {
            return java.util.Optional.empty();
        }
        var role = roles.findTeamRole(team.id(), invitation.roleId());
        var held = roles.teamPermissions(invitation.invitedBy(), team.id());
        if (role.isEmpty() || role.get().locked() || !held.contains(INVITE)
                || !held.containsAll(role.get().permissions())) {
            return java.util.Optional.empty();
        }
        return users.find(invitation.invitedBy()).map(sender -> new Offer(invitation.id(), invitation.email(),
                team.id(), team.name(), role.get().id(), role.get().name(), sender.id(), sender.displayName(),
                invitation.expiresAt()));
    }

    /**
     * Reads an invitation and its team, and with hold keeps the team until the transaction ends. Only the team's id is
     * read before it is held, so that the invitation is read as it then stands.
     */
    private Offer find(java.util.Optional<UUID> teamId, Supplier<java.util.Optional<TeamInvitation>> read,
            boolean hold) {
        var id = teamId.orElseThrow(TeamInvitations::spent);
        var team = (hold ? teams.lock(id) : teams.findById(id).filter(t -> !t.deleted()))
                .orElseThrow(TeamInvitations::spent);
        var invitation = read.get().orElseThrow(TeamInvitations::spent);
        return stands(invitation, team).orElseThrow(TeamInvitations::spent);
    }

    private Offer offer(String token, boolean hold) {
        limiter.hit(LINKS, RequestInfo.current().map(RequestInfo::network).orElse("unknown"));
        var hash = Tokens.hash(token == null ? "" : token);
        return find(invitations.teamOfToken(hash), () -> invitations.findByToken(hash), hold);
    }

    /** What a link offers, without answering it. */
    @Transactional(readOnly = true)
    public Offer look(String token) {
        return offer(token, false);
    }

    /** {@link #look} for someone about to accept: the team is held until the transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Offer claim(String token) {
        return offer(token, true);
    }

    private Account signedIn() {
        return users.find(TeamChanges.caller()).filter(a -> a.status() == AccountStatus.ACTIVE)
                .orElseThrow(ApiException::unauthorized);
    }

    /** Joins the signed-in person to the team that invited their address, which they must have shown to be theirs. */
    public UUID accept(String token) {
        var account = signedIn();
        return transaction.execute(status -> {
            var offer = claim(token);
            if (account.email() == null || !account.email().equalsIgnoreCase(offer.email())) {
                throw ApiException.of(ErrorCode.FORBIDDEN, Message.INVITATION_FOR_ANOTHER,
                        Map.of("email", offer.email()));
            }
            if (account.emailVerifiedAt() == null) {
                throw ApiException.of(ErrorCode.EMAIL_UNVERIFIED, Message.CONFIRM_THEN_ACCEPT);
            }
            join(offer, account);
            return offer.teamId();
        });
    }

    /** The person is in the team, the invitation is used up and its sender is told. The team must be held. */
    private void join(Offer offer, Account account) {
        var teamId = offer.teamId();
        var before = members.ofUser(teamId, account.id());
        var outside = before.isEmpty() || before.get().status().equals(TeamMember.REMOVED);
        if (outside) {
            // The invitation held a seat. The plan may allow fewer now than when it was sent.
            changes.seat(teamId, "", false);
            changes.admit(teamId, account.id(), offer.roleId(), offer.invitedById());
        } else if (before.get().status().equals(TeamMember.SUSPENDED)) {
            throw ApiException.of(ErrorCode.FORBIDDEN, Message.MEMBERSHIP_SUSPENDED);
        }
        // Already in: the invitation is used up and their role stays as it is.
        invitations.findById(offer.invitationId()).ifPresent(i -> i.answer("accepted", clock.instant()));
        changes.record("team.invitation_accepted", teamId, "invitation", offer.invitationId(), Map.of());
        var team = teams.findById(teamId).orElseThrow();
        changes.tell(offer.invitedById(), Event.TEAM_INVITATION_ACCEPTED, team, "/teams/" + teamId + "/members",
                Map.of("Member", account.displayName()));
    }

    private void decline(Offer offer) {
        invitations.findById(offer.invitationId()).ifPresent(i -> i.answer("rejected", clock.instant()));
        changes.record("team.invitation_rejected", offer.teamId(), "invitation", offer.invitationId(), Map.of());
    }

    /** Declines an invitation. Holding the link is enough. */
    public void reject(String token) {
        transaction.executeWithoutResult(status -> decline(claim(token)));
    }

    /** The invitations waiting for the signed-in person's address, if it is shown to be theirs. */
    @Transactional(readOnly = true)
    public List<Offer> mine() {
        var account = signedIn();
        if (account.email() == null || account.emailVerifiedAt() == null) {
            return List.of();
        }
        var out = new ArrayList<Offer>();
        for (var invitation : invitations.waitingFor(account.email().toLowerCase(Locale.ROOT))) {
            teams.findById(invitation.teamId()).filter(t -> !t.deleted())
                    .flatMap(team -> stands(invitation, team)).ifPresent(out::add);
        }
        return out;
    }

    /**
     * Accepts or declines, from within the application, an invitation to the signed-in person's address. Anyone else is
     * told there is no such invitation.
     */
    public UUID answerMine(UUID invitationId, boolean accept) {
        var account = signedIn();
        return transaction.execute(status -> {
            var mine = account.email() != null && account.emailVerifiedAt() != null && invitations
                    .addressOf(invitationId).filter(account.email()::equalsIgnoreCase).isPresent();
            if (!mine) {
                throw ApiException.notFound();
            }
            var offer = find(invitations.teamOf(invitationId), () -> invitations.findById(invitationId), true);
            if (accept) {
                join(offer, account);
            } else {
                decline(offer);
            }
            return offer.teamId();
        });
    }
}
