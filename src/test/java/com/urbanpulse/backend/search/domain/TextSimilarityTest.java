package com.urbanpulse.backend.search.domain;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Parecido de texto de los candidatos a duplicado (spec search/014). */
class TextSimilarityTest {

    @Test
    void textosParecidosPuntuanMasQueTextosDistintos() {
        // criterio 1
        double parecidos = TextSimilarity.of("Farola apagada en la esquina", null,
                "La farola de la esquina no se enciende", null);
        double distintos = TextSimilarity.of("Farola apagada en la esquina", null, "Contenedor lleno de basura", null);

        assertThat(parecidos).isCloseTo(2.0 / 3, within(1e-9));
        assertThat(distintos).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "'FAROLAS apagadas', 'farola apagada'",
            "'Bache en la calzada!', 'bache, calzada'",
            "'Árbol caído', 'arbol CAIDO'",
    })
    void mayusculasTildesSignosYPluralesNoCuentan(String left, String right) {
        // criterio 4
        assertThat(TextSimilarity.of(left, null, right, null)).isEqualTo(1.0);
    }

    @Test
    void sinPalabrasUtilesElParecidoEsCero() {
        // criterio 3: solo palabras vacías o demasiado cortas
        assertThat(TextSimilarity.of("En la de", null, "Farola apagada", null)).isZero();
        assertThat(TextSimilarity.of("Por que no", null, "Para los que", null)).isZero();
    }

    @Test
    void sinDescripcionSeComparaSoloElTitulo() {
        // criterio 5
        assertThat(TextSimilarity.of("Farola apagada", null, "Farola apagada", "  ")).isEqualTo(1.0);
        assertThat(TextSimilarity.of("Farola apagada", "", "Farola apagada", null)).isEqualTo(1.0);
    }

    @Tag("regression")
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void unaDescripcionQueSoloTieneUnaNoCuenta(String missing) {
        // criterio 5: con títulos distintos, que la descripción de una repita el título de la otra no suma (revisión de #403)
        assertThat(TextSimilarity.of("Farola apagada", missing, "Contenedor roto", "Farola apagada")).isZero();
        assertThat(TextSimilarity.of("Contenedor roto", "Farola apagada", "Farola apagada", missing)).isZero();
    }

    @Test
    void unaDescripcionLargaNoEscondeUnTituloIgual() {
        // criterio 6
        double similarity = TextSimilarity.of("Farola apagada", "Desde ayer por la noche no luce y la calle está a oscuras",
                "Farola apagada", "Lo vi al volver del trabajo");

        assertThat(similarity).isEqualTo(1.0);
    }

    @Test
    void laDescripcionPuedeConfirmarElParecido() {
        double soloTitulos = TextSimilarity.of("Problema en el parque", null, "Aviso urgente", null);
        double conDescripcion = TextSimilarity.of("Problema en el parque", "Columpio roto",
                "Aviso urgente", "El columpio del parque está roto");

        assertThat(soloTitulos).isZero();
        assertThat(conDescripcion).isGreaterThan(0.5);
    }

    @Test
    void lasRaicesSonLasCincoPrimerasLetras() {
        assertThat(TextSimilarity.stems("Encendida encendido luz")).containsExactlyInAnyOrder("encen", "luz");
        assertThat(TextSimilarity.stems(null)).isEmpty();
    }
}
