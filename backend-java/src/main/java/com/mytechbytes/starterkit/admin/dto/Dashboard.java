package com.mytechbytes.starterkit.admin.dto;

import java.util.Map;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mytechbytes.starterkit.users.dto.UserResponse;

/** The dashboard. A part is null for someone who may not see what it counts; modules add parts of their own. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record Dashboard(Totals totals, Growth users, Growth teams, List<Comparison> registrations, SignIns signIns,
        @JsonAnyGetter Map<String, Object> more, List<UserResponse> recentUsers, List<AdminViews.Activity> activity,
        List<TeamSize> largestTeams, List<AdminViews.HealthItem> health) {

    public record Totals(long users, long activeUsers, long teams, long invitations) {
    }

    /** The total at each day's end, and how many more or fewer were added than in the period before, in percent. */
    public record Growth(List<Long> trend, double change) {
    }

    public record Comparison(String date, long current, long previous) {
    }

    public record DayCount(String date, long value) {
    }

    public record SignIns(long total, double change, List<DayCount> days) {
    }

    public record TeamSize(UUID id, String name, long members) {
    }
}
