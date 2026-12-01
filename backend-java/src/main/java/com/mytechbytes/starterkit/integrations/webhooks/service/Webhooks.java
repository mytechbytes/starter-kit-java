package com.mytechbytes.starterkit.integrations.webhooks.service;

import com.mytechbytes.starterkit.teams.service.TeamPrograms.TeamEvent;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BiConsumer;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.rbac.service.TeamHolder;
import com.mytechbytes.starterkit.teams.service.PlanLimits;
import com.mytechbytes.starterkit.integrations.webhooks.dto.WebhookViews;
import com.mytechbytes.starterkit.integrations.webhooks.entity.Webhook;
import com.mytechbytes.starterkit.integrations.webhooks.entity.WebhookDelivery;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookDeliveryRepository;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Telling other systems what happens in a team: a signed request to an address someone in the team set up, for each
 * event they chose. A webhook sends only while whoever last set it up could still set it up and see what it sends.
 */
@Service
public class Webhooks {

    private static final String UPDATE = "team:integrations.webhook.update";
    private static final int MOST_EACH = 10;
    private static final int MAX_DESCRIPTION = 200;
    private static final String SECRET_PREFIX = "whsec_";

    private final WebhookRepository hooks;
    private final WebhookDeliveryRepository deliveries;
    private final RoleService roles;
    private final TeamHolder teams;
    private final PlanLimits plans;
    private final OutboundGuard guard;
    private final SecretBox box;
    private final AuditRecorder audit;
    private final JsonMapper json;
    private final TransactionTemplate transaction;
    private final Clock clock;

    private final WebhookEvents known;

    Webhooks(WebhookRepository hooks, WebhookDeliveryRepository deliveries, RoleService roles, TeamHolder teams,
            PlanLimits plans, WebhookGuard guard, SecretBox box, AuditRecorder audit, JsonMapper json,
            TransactionTemplate transaction, Clock clock, WebhookEvents known) {
        this.known = known;
        this.hooks = hooks;
        this.deliveries = deliveries;
        this.roles = roles;
        this.teams = teams;
        this.plans = plans;
        this.guard = guard.guard();
        this.box = box;
        this.audit = audit;
        this.json = json;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Binds a sealed secret to its own record. */
    static byte[] context(UUID webhookId) {
        return ("webhook:" + webhookId).getBytes(StandardCharsets.UTF_8);
    }

    /** Whether a person may set up a webhook for these events, now. */
    boolean allows(UUID teamId, UUID userId, List<String> events) {
        var needed = new TreeSet<String>();
        needed.add(UPDATE);
        events.forEach(name -> known.named(name).ifPresent(event -> needed.add(event.needs())));
        return roles.heldInTeam(userId, teamId).containsAll(needed);
    }

    /** An address without what follows its host. */
    private static String shortened(String address) {
        try {
            var uri = URI.create(address);
            return uri.getScheme() + "://" + uri.getRawAuthority() + "/…";
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static UUID caller() {
        return Principal.current().filter(who -> who.key() == null).orElseThrow(ApiException::forbidden).userId();
    }

    /** A team's webhooks. */
    @Transactional(readOnly = true)
    public WebhookViews.Hooks list(UUID teamId) {
        var held = roles.heldInTeam(caller(), teamId);
        var may = held.contains(UPDATE);
        var items = hooks.of(teamId).stream().map(row -> {
            var hook = hooks.find((UUID) row[0]).orElseThrow();
            var events = Arrays.asList(hook.events());
            // An address can hold a receiver's password: those who may not set webhooks up see where it leads, no more.
            return new WebhookViews.Hook(hook.id(), may ? hook.url() : shortened(hook.url()), hook.description(),
                    events, hook.enabled(), !allows(teamId, hook.keptBy(), events), (String) row[2],
                    NativePage.moment(row[3]), NativePage.moment(row[4]));
        }).toList();
        var offered = may ? known.all().stream().filter(event -> held.contains(event.needs()))
                .map(TeamEvent::name).toList() : List.<String>of();
        return new WebhookViews.Hooks(items, offered);
    }

    private record Caller(UUID id, List<String> held) {
    }

    /** Runs a change to a team's webhooks: the team is held, and the caller's right asked for again. */
    private void change(UUID teamId, java.util.function.Consumer<Caller> work) {
        var by = caller();
        transaction.executeWithoutResult(status -> {
            teams.hold(teamId);
            var held = roles.heldInTeam(by, teamId);
            if (held.isEmpty()) {
                throw ApiException.notFound();
            }
            if (!held.contains(UPDATE)) {
                throw ApiException.forbidden();
            }
            work.accept(new Caller(by, held));
        });
    }

    private void one(UUID teamId, UUID id, BiConsumer<Webhook, Caller> work) {
        change(teamId, who -> work.accept(hooks.find(id).filter(hook -> hook.teamId().equals(teamId))
                .orElseThrow(ApiException::notFound), who));
    }

    /** Puts a draft into a webhook, refusing what is wrong with it. */
    private void apply(Webhook hook, WebhookViews.Draft draft, Caller who) {
        var problems = new LinkedHashMap<String, Text>();
        var url = draft.url() == null ? hook.url() : draft.url().strip();
        try {
            guard.check(url);
        } catch (OutboundGuard.Refused e) {
            problems.put("url", Text.of(Message.PUBLIC_ADDRESS));
        }
        var description = draft.description() == null ? hook.description()
                : String.join(" ", draft.description().strip().split("\\s+"));
        if (description.codePointCount(0, description.length()) > MAX_DESCRIPTION) {
            problems.put("description", Text.of(Message.MAX_200));
        }
        var events = draft.events() == null ? Arrays.asList(hook.events())
                : new ArrayList<>(new TreeSet<>(draft.events().stream().filter(java.util.Objects::nonNull).toList()));
        if (events.isEmpty()) {
            problems.put("events", Text.of(Message.CHOOSE_EVENT));
        }
        for (var name : events) {
            var event = known.named(name);
            if (event.isEmpty()) {
                problems.put("events", Text.of(Message.NO_SUCH_EVENT));
            } else if (!who.held().contains(event.get().needs())) {
                problems.put("events", Text.of(Message.EVENTS_YOU_SEE));
            }
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        hook.write(url, description, events.toArray(String[]::new),
                draft.enabled() == null ? hook.enabled() : draft.enabled());
    }

    /** Makes the caller the one a webhook is kept by, if they can see all it sends. */
    private void keep(Webhook hook, Caller who) {
        for (var name : hook.events()) {
            if (known.named(name).filter(event -> !who.held().contains(event.needs())).isPresent()) {
                throw ApiException.of(ErrorCode.FORBIDDEN, Message.SENDS_UNSEEN);
            }
        }
        hook.keep(who.id());
    }

    private String newSecret(Webhook hook) {
        var plain = SECRET_PREFIX + Tokens.next();
        hook.secret(box.seal(plain.getBytes(StandardCharsets.UTF_8), context(hook.id())));
        return plain;
    }

    private void record(String action, Webhook hook) {
        // The host alone: an address can hold a password of the receiver's in its path.
        var host = "";
        try {
            host = URI.create(hook.url()).getRawAuthority();
        } catch (IllegalArgumentException e) {
            // an address that cannot be read has no host to name
        }
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, action, "webhook", hook.id(), hook.teamId(),
                Map.of("host", host == null ? "" : host, "events", Arrays.asList(hook.events()))));
    }

    /** Adds a webhook, switched on, and returns the secret it signs with: the only time that can be seen. */
    public String create(UUID teamId, WebhookViews.Draft draft) {
        var secret = new String[1];
        change(teamId, who -> {
            var count = hooks.of(teamId).size();
            if (count >= MOST_EACH) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.TOO_MANY_WEBHOOKS);
            }
            plans.room(teamId, "webhooks", count);
            var hook = new Webhook(Ids.next(), teamId, who.id(), clock.instant());
            apply(hook, draft, who);
            secret[0] = newSecret(hook);
            hooks.saveAndFlush(hook);
            record("integration.webhook_added", hook);
        });
        return secret[0];
    }

    /** Changes a webhook. Whoever saves it keeps it from then on. */
    public void update(UUID teamId, UUID id, WebhookViews.Draft draft) {
        one(teamId, id, (hook, who) -> {
            apply(hook, draft, who);
            keep(hook, who);
            hooks.saveAndFlush(hook);
            record("integration.webhook_changed", hook);
        });
    }

    /** Replaces the signing secret and returns the new one. The old one signs nothing from then on. */
    public String replaceSecret(UUID teamId, UUID id) {
        var secret = new String[1];
        one(teamId, id, (hook, who) -> {
            keep(hook, who);
            secret[0] = newSecret(hook);
            hooks.saveAndFlush(hook);
            record("integration.webhook_secret_replaced", hook);
        });
        return secret[0];
    }

    /** Removes a webhook and what was waiting to be sent to it. */
    public void delete(UUID teamId, UUID id) {
        one(teamId, id, (hook, who) -> {
            record("integration.webhook_removed", hook);
            hooks.delete(hook);
        });
    }

    /** Refuses to queue for a webhook that would not send. */
    private void sendable(Webhook hook) {
        if (!hook.enabled()) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.WEBHOOK_OFF);
        }
        if (!allows(hook.teamId(), hook.keptBy(), Arrays.asList(hook.events()))) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.WEBHOOK_STOPPED);
        }
    }

    void queue(UUID webhookId, String event, String payload) {
        deliveries.save(new WebhookDelivery(Ids.next(), webhookId, event, payload, clock.instant()));
    }

    /** What a receiver is sent. */
    String payload(UUID eventId, String type, UUID teamId, UUID actorId, Object data) {
        var out = new LinkedHashMap<String, Object>();
        // The same for every webhook told of the event, and when it is sent again.
        out.put("id", eventId);
        out.put("type", type);
        out.put("createdAt", clock.instant());
        out.put("teamId", teamId);
        out.put("actorId", actorId);
        out.put("data", data);
        return json.writeValueAsString(out);
    }

    /** Sends a webhook a ping. */
    public void test(UUID teamId, UUID id) {
        one(teamId, id, (hook, who) -> {
            sendable(hook);
            queue(id, WebhookEvents.PING, payload(Ids.next(), WebhookEvents.PING, teamId, who.id(), Map.of()));
        });
    }

    /** Sends what a delivery held once more, with the same event id. */
    public void again(UUID teamId, UUID id, UUID deliveryId) {
        one(teamId, id, (hook, who) -> {
            var delivery = deliveries.findById(deliveryId).filter(d -> d.webhookId().equals(id))
                    .orElseThrow(ApiException::notFound);
            sendable(hook);
            if (known.named(delivery.event()).filter(e -> !who.held().contains(e.needs())).isPresent()) {
                throw ApiException.forbidden();
            }
            queue(id, delivery.event(), delivery.payload());
        });
    }

    /** What was sent to a team's webhook, the newest first. */
    @Transactional(readOnly = true)
    public ListPage<WebhookViews.Delivery> deliveries(UUID teamId, UUID id, ListQuery query) {
        hooks.find(id).filter(hook -> hook.teamId().equals(teamId)).orElseThrow(ApiException::notFound);
        var held = roles.heldInTeam(caller(), teamId);
        var page = deliveries.of(id, PageRequest.of(query.page() - 1, query.pageSize()));
        return ListPage.of(page.getContent().stream().map(d -> {
            // What was sent is shown only to those who could have it sent: it can say more than they may read.
            var shown = known.named(d.event()).filter(e -> !held.contains(e.needs())).isEmpty();
            Map<String, Object> payload = shown
                    ? json.readValue(d.payload(), new TypeReference<Map<String, Object>>() { }) : null;
            return new WebhookViews.Delivery(d.id(), d.event(), d.status(), d.attempts(), d.responseStatus(),
                    d.lastError() == null ? "" : d.lastError(), payload, d.createdAt(), d.sentAt(),
                    d.status().equals("pending") ? d.nextAttemptAt() : null);
        }).toList(), page.getTotalElements(), query);
    }
}
