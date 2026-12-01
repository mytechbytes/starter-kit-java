package com.mytechbytes.starterkit.admin.service;

import java.util.LinkedHashMap;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AuditFilter;
import com.mytechbytes.starterkit.admin.dto.Dashboard;
import com.mytechbytes.starterkit.admin.repository.AdminLists;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import org.springframework.stereotype.Service;

/** The figures of the dashboard. Each part is given to those who may see what it counts, and is null for others. */
@Service
public class DashboardService {

    /** Actions too common to be worth showing as recent activity. */
    private static final List<String> QUIET = List.of("session.started", "sessions.ended");

    private final AdminLists lists;
    private final Directory directory;
    private final AuditBrowser audit;
    private final Monitor monitor;
    private final RoleService roles;
    private final Clock clock;
    private final List<DashboardPart> parts;

    DashboardService(AdminLists lists, Directory directory, AuditBrowser audit, Monitor monitor, RoleService roles,
            Clock clock, List<DashboardPart> parts) {
        this.parts = parts;
        this.lists = lists;
        this.directory = directory;
        this.audit = audit;
        this.monitor = monitor;
        this.roles = roles;
        this.clock = clock;
    }

    static double change(long now, long before) {
        if (before == 0) {
            return now == 0 ? 0 : 100;
        }
        return Math.round((double) (now - before) / before * 1000) / 10.0;
    }

    /** Counts laid over the days from a first one, with zero where there is none. */
    private static long[] spread(Map<String, Long> counts, LocalDate first, int days) {
        var out = new long[days];
        for (var i = 0; i < days; i++) {
            out[i] = counts.getOrDefault(first.plusDays(i).toString(), 0L);
        }
        return out;
    }

    private static long sum(long[] values, int from, int to) {
        var total = 0L;
        for (var i = from; i < to; i++) {
            total += values[i];
        }
        return total;
    }

    /** What was added each day, over two periods, turned into totals and a change. */
    private static Dashboard.Growth growth(long total, long[] twice) {
        var days = twice.length / 2;
        var added = sum(twice, days, twice.length);
        var running = total - added;
        var trend = new ArrayList<Long>();
        for (var i = days; i < twice.length; i++) {
            running += twice[i];
            trend.add(running);
        }
        return new Dashboard.Growth(trend, change(added, sum(twice, 0, days)));
    }

    /** The figures of the last so many days. */
    public Dashboard overview(int days) {
        var caller = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        var may = Set.copyOf(roles.platformPermissions(caller));
        var today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        var since = today.minusDays(days - 1L);
        var before = since.minusDays(days);
        var from = before.atStartOfDay(ZoneOffset.UTC).toInstant();
        var counts = lists.counts(since.atStartOfDay(ZoneOffset.UTC).toInstant());
        var totals = new Dashboard.Totals(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue(),
                ((Number) counts[2]).longValue(), ((Number) counts[3]).longValue());
        var users = spread(lists.byDay(AdminLists.Counted.ACCOUNTS, from), before, 2 * days);
        var teams = spread(lists.byDay(AdminLists.Counted.TEAMS, from), before, 2 * days);
        var entered = spread(lists.byDay(AdminLists.Counted.SIGN_INS, from), before, 2 * days);
        var registrations = new ArrayList<Dashboard.Comparison>();
        var signedIn = new ArrayList<Dashboard.DayCount>();
        for (var i = 0; i < days; i++) {
            var date = since.plusDays(i).toString();
            registrations.add(new Dashboard.Comparison(date, users[days + i], users[i]));
            signedIn.add(new Dashboard.DayCount(date, entered[days + i]));
        }
        var total = sum(entered, days, 2 * days);
        var newest = new ListQuery(1, 5, "createdAt", true);
        var recent = may.contains("platform:users.user.read")
                ? directory.people("", null, null, newest).items() : null;
        var activity = may.contains("platform:audit.log.read")
                ? audit.activity(new AuditFilter("", null, null, null, null, null, null, QUIET),
                        new ListQuery(1, 8, "at", true)).items()
                : null;
        var largest = may.contains("platform:teams.team.read")
                ? lists.largestTeams(5).stream().map(row -> new Dashboard.TeamSize((UUID) row[0], (String) row[1],
                        ((Number) row[2]).longValue())).toList()
                : null;
        var more = new LinkedHashMap<String, Object>();
        parts.forEach(part -> more.put(part.key(), may.contains(part.needs()) ? part.read() : null));
        return new Dashboard(totals, growth(totals.users(), users), growth(totals.teams(), teams), registrations,
                new Dashboard.SignIns(total, change(total, sum(entered, 0, days)), signedIn), more, recent, activity,
                largest, monitor.health());
    }
}
