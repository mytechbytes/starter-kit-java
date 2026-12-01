package com.mytechbytes.starterkit.common.list;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;

/** Reads the first rows that hold the words, for a search. */
public final class RecordSearch {

    private RecordSearch() {
    }

    /**
     * What begins with the words comes first, then the rest, each by name. The query's rows have an id; query, within,
     * name and the columns are expressions of them, written in the program. within narrows them to the teams, bound as
     * {@code :teams}; with no teams given, nothing is narrowed.
     */
    @SuppressWarnings("unchecked")
    public static List<Object[]> find(EntityManager database, String query, String within, String name, String words,
            List<UUID> teams, int most, String... columns) {
        var matched = Arrays.stream(columns).map(column -> column + " ILIKE :anywhere")
                .collect(Collectors.joining(" OR "));
        var narrowed = teams == null ? "" : " AND " + within;
        var like = Search.like(words);
        var found = database.createNativeQuery(query + " WHERE (" + matched + ")" + narrowed + " ORDER BY (" + name
                + " ILIKE :begins) DESC, lower(" + name + "), id")
                .setParameter("anywhere", like).setParameter("begins", like.substring(1)).setMaxResults(most);
        if (teams != null) {
            found.setParameter("teams", teams);
        }
        return found.getResultList();
    }
}
