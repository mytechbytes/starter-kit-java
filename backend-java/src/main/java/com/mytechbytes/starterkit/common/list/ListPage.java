package com.mytechbytes.starterkit.common.list;

import java.util.List;

/** One page of a list. */
public record ListPage<T>(List<T> items, long total, int page, int pageSize) {

    public static <T> ListPage<T> of(List<T> items, long total, ListQuery query) {
        return new ListPage<>(items, total, query.page(), query.pageSize());
    }
}
