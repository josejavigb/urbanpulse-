package com.urbanpulse.audit.query;

import java.util.List;
import java.util.function.Function;

/** Página por cursor (ADR-0008): los elementos y el token de la siguiente, o null si es la última. */
record CursorPage<T>(List<T> items, String nextPageToken) {

    // Hay que leer pageSize + 1: el elemento de más dice que hay otra página
    static <T> CursorPage<T> of(List<T> fetched, int pageSize, Function<T, String> tokenAfter) {
        if (fetched.size() <= pageSize) {
            return new CursorPage<>(fetched, null);
        }
        List<T> items = List.copyOf(fetched.subList(0, pageSize));
        return new CursorPage<>(items, tokenAfter.apply(items.get(pageSize - 1)));
    }
}
