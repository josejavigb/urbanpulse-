package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.data.domain.Limit;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Paginación por cursor de los listados de lifecycle (ADR-0008): historiales de estado, asignaciones y prioridad, y
 * notificaciones del usuario.
 */
final class CursorPages {

    /** Fila de más que se lee para saber si hay página siguiente (CursorPage.of). */
    private static final int LOOK_AHEAD = 1;

    private CursorPages() {
    }

    /**
     * Decodifica el token de página, o devuelve null si no hay token (primera página). Un token no válido lanza
     * InvalidPageTokenException (400 INVALID_PAGE_TOKEN).
     */
    static PageCursor decode(String pageToken) {

        if (pageToken == null) {
            return null;
        }
        return PageCursor.decode(pageToken);
    }

    /**
     * Lee una página y la convierte en CursorPage. Sin cursor lee la primera página con firstPage; con cursor, la
     * siguiente con nextPage. Las dos consultas reciben el límite de filas, pageSize más una.
     *
     * @param cursor   cursor de la página anterior, o null para la primera
     * @param pageSize tamaño de página pedido
     * @param firstPage consulta de la primera página
     * @param nextPage consulta de la página que sigue al cursor
     * @param cursorOf cursor de una fila, para el token de la página siguiente
     * @param toItem   conversión de cada fila al elemento de la respuesta
     */
    static <E, T> CursorPage<T> fetch(PageCursor cursor, int pageSize, Function<Limit, List<E>> firstPage,
                                      BiFunction<PageCursor, Limit, List<E>> nextPage,
                                      Function<E, PageCursor> cursorOf, Function<E, T> toItem) {

        Limit limit = Limit.of(pageSize + LOOK_AHEAD);
        List<E> fetched;
        if (cursor == null) {
            fetched = firstPage.apply(limit);
        } else {
            fetched = nextPage.apply(cursor, limit);
        }
        return CursorPage.of(fetched, pageSize, cursorOf, toItem);
    }
}
