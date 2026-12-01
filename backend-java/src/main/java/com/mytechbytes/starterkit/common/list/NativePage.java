package com.mytechbytes.starterkit.common.list;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;

/**
 * One page of a native query whose filters and order vary with the request. Every value goes as a parameter, and every
 * name that goes into the text comes from a fixed table of the caller's.
 */
public final class NativePage {

    /** The rows of a page and how many there are in all. */
    public record Rows(List<Object[]> rows, long total) {
    }

    private final EntityManager database;
    private final String query;
    private final List<String> conditions = new ArrayList<>();
    private final Map<String, Object> values = new LinkedHashMap<>();

    /** {@code query} ends before WHERE, and selects from something that has an "id". */
    public NativePage(EntityManager database, String query) {
        this.database = database;
        this.query = query;
    }

    /** Gives a value the name the query uses for it. */
    public NativePage value(String name, Object value) {
        values.put(name, value);
        return this;
    }

    public NativePage where(String condition) {
        conditions.add(condition);
        return this;
    }

    /** Matches words in any of the columns. */
    public NativePage search(String words, String... columns) {
        if (words != null && !words.isEmpty()) {
            value("search", Search.like(words));
            where("(" + String.join(" OR ", java.util.Arrays.stream(columns)
                    .map(column -> column + " ILIKE :search").toList()) + ")");
        }
        return this;
    }

    /** {@code order} is an expression of the caller's own, never one from outside. */
    @SuppressWarnings("unchecked")
    public Rows read(String order, boolean descending, int limit, int offset) {
        var filter = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        var count = database.createNativeQuery("SELECT count(*) FROM (" + query + filter + ") AS counted");
        var page = database.createNativeQuery(query + filter + " ORDER BY " + order + (descending ? " DESC" : "")
                + " NULLS LAST, id LIMIT " + limit + " OFFSET " + offset);
        values.forEach((name, value) -> {
            count.setParameter(name, value);
            page.setParameter(name, value);
        });
        return new Rows((List<Object[]>) page.getResultList(), ((Number) count.getSingleResult()).longValue());
    }

    /** A moment as a native query gives it. */
    public static Instant moment(Object value) {
        return switch (value) {
            case null -> null;
            case Instant instant -> instant;
            case OffsetDateTime offset -> offset.toInstant();
            case Timestamp stamp -> stamp.toInstant();
            default -> throw new IllegalStateException("not a moment: " + value.getClass().getName());
        };
    }
}
