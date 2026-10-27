package com.urbanpulse.backend.shared;

import java.util.List;
import java.util.function.Function;

/**
 * Pagina de una consulta paginada por cursor (ADR-0008): los elementos y el token de la siguiente,
 * o null si es la ultima.
 */
public record CursorPage<T>(List<T> items, String nextPageToken) {

    /**
     * Construye la pagina a partir de las filas leidas: hay que leer pageSize + 1. Si llegan mas de
     * pageSize, hay pagina siguiente y su token sale de la ultima fila devuelta.
     */
    public static <E, T> CursorPage<T> of(List<E> fetched, int pageSize,
                                          Function<E, PageCursor> cursorOf, Function<E, T> toItem) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("pageSize debe ser al menos 1: " + pageSize);
        }
        boolean hasNext = fetched.size() > pageSize;
        List<E> rows = hasNext ? fetched.subList(0, pageSize) : fetched;
        String nextPageToken = hasNext ? cursorOf.apply(rows.get(pageSize - 1)).encode() : null;
        return new CursorPage<>(rows.stream().map(toItem).toList(), nextPageToken);
    }
}
