package com.mytechbytes.starterkit.common.list;

import java.util.LinkedHashMap;
import java.util.Map;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;

/**
 * Which page of a list is asked for, and in what order. sort is one of the names the list offers; "-name" asked for it
 * reversed.
 */
public record ListQuery(int page, int pageSize, String sort, boolean descending) {

    /** How much one request can ask for. */
    public static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_PAGE = 1_000_000;

    private static int number(String value, int fallback, int most, String name) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            var n = Integer.parseInt(value);
            if (n >= 1 && n <= most) {
                return n;
            }
        } catch (NumberFormatException e) {
            // said below
        }
        throw ApiException.field(name, Message.WHOLE_NUMBER, Map.of("most", most));
    }

    /**
     * Reads page, pageSize and sort. The first of {@code sorts} is used when none is asked for; anything not among them
     * is refused.
     */
    public static ListQuery of(String page, String pageSize, String sort, String... sorts) {
        var numbers = new LinkedHashMap<String, Integer>();
        numbers.put("page", number(page, 1, MAX_PAGE, "page"));
        numbers.put("pageSize", number(pageSize, 10, MAX_PAGE_SIZE, "pageSize"));
        var asked = sort == null || sort.isEmpty() ? sorts[0] : sort;
        var descending = asked.startsWith("-");
        var column = descending ? asked.substring(1) : asked;
        for (var allowed : sorts) {
            if (column.equals(allowed.startsWith("-") ? allowed.substring(1) : allowed)) {
                return new ListQuery(numbers.get("page"), numbers.get("pageSize"), column, descending);
            }
        }
        throw ApiException.invalid(Map.of("sort", Message.CANNOT_ORDER), Message.CANNOT_ORDER);
    }
}
