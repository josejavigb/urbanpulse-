package com.urbanpulse.backend.shared;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CursorPageTest {

    private record Row(long id, Instant createdAt) {
        PageCursor cursor() {
            return new PageCursor(createdAt, id);
        }
    }

    private static final Row FIRST = new Row(30L, Instant.parse("2026-10-25T09:00:00Z"));
    private static final Row SECOND = new Row(20L, Instant.parse("2026-10-24T18:11:00Z"));
    private static final Row THIRD = new Row(10L, Instant.parse("2026-10-23T08:00:00Z"));

    @Test
    void of_withMoreThanPageSize_returnsPageSizeItemsAndTokenOfLastItem() {
        // given
        List<Row> fetched = List.of(FIRST, SECOND, THIRD);

        // when
        CursorPage<Long> page = CursorPage.of(fetched, 2, Row::cursor, Row::id);

        // then
        assertThat(page.items()).containsExactly(30L, 20L);
        assertThat(page.nextPageToken()).isEqualTo(new PageCursor(SECOND.createdAt(), SECOND.id()).encode());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void of_withPageSizeOrFewer_returnsAllWithoutToken(int fetchedCount) {
        // given
        List<Row> fetched = List.of(FIRST, SECOND).subList(0, fetchedCount);

        // when
        CursorPage<Long> page = CursorPage.of(fetched, 2, Row::cursor, Row::id);

        // then
        assertThat(page.items()).hasSize(fetchedCount);
        assertThat(page.items().get(0)).isEqualTo(30L);
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    void of_withNoRows_returnsEmptyWithoutToken() {
        // given
        List<Row> fetched = List.of();

        // when
        CursorPage<Long> page = CursorPage.of(fetched, 2, Row::cursor, Row::id);

        // then
        assertThat(page.items()).isEmpty();
        assertThat(page.nextPageToken()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void of_withPageSizeBelowOne_throwsIllegalArgument(int pageSize) {
        // when / then: CursorPage.of es API publica (P3 la reutilizara); un pageSize < 1 es un error del llamador
        assertThatThrownBy(() -> CursorPage.of(List.<Row>of(), pageSize, Row::cursor, Row::id))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
