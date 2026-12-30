package com.urbanpulse.backend.search.domain;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parecido entre los textos de dos incidencias, de 0 a 1 (spec search/014, decisiones 1 y 2): palabras en minúsculas,
 * sin tildes ni palabras vacías, reducidas a sus 5 primeras letras y comparadas con el coeficiente de Dice.
 */
public final class TextSimilarity {

    static final int MIN_WORD_LENGTH = 3;
    static final int STEM_LENGTH = 5;

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");

    // Palabras vacías frecuentes en los avisos, ya sin tildes; las de menos de 3 letras se quitan por longitud
    private static final Set<String> STOP_WORDS = Set.of(
            "los", "las", "del", "por", "para", "con", "sin", "una", "uno", "unos", "unas", "que", "como", "pero",
            "sus", "mas", "muy", "hay", "esta", "este", "esto", "estan", "estas", "estos", "eso", "esa", "ese",
            "desde", "hasta", "sobre", "entre", "tras", "ante", "bajo", "cerca", "junto", "frente", "donde",
            "cuando", "todo", "toda", "todos", "todas", "otro", "otra", "otros", "otras", "tiene", "tienen",
            "hace", "lleva", "dias", "aqui", "alli", "nuestra", "nuestro", "calle", "avenida", "plaza");

    private TextSimilarity() {
    }

    /**
     * Si las dos tienen descripción, el mayor parecido entre los títulos y entre título y descripción juntos: una
     * descripción larga puede confirmar el parecido, pero no esconder un título igual. Si a cualquiera le falta, solo
     * los títulos (decisión 2, criterios 5 y 6).
     */
    public static double of(String title, String description, String otherTitle, String otherDescription) {
        double titles = dice(stems(title), stems(otherTitle));
        if (isBlank(description) || isBlank(otherDescription)) return titles;
        double full = dice(stems(title + " " + description), stems(otherTitle + " " + otherDescription));
        return Math.max(titles, full);
    }

    static Set<String> stems(String text) {
        Set<String> stems = new HashSet<>();
        if (text == null) return stems;
        String plain = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT);
        for (String word : SEPARATORS.split(plain)) {
            if (word.length() < MIN_WORD_LENGTH || STOP_WORDS.contains(word)) continue;
            stems.add(word.length() > STEM_LENGTH ? word.substring(0, STEM_LENGTH) : word);
        }
        return stems;
    }

    static double dice(Set<String> left, Set<String> right) {
        if (left.isEmpty() || right.isEmpty()) return 0.0;
        long common = left.stream().filter(right::contains).count();
        return 2.0 * common / (left.size() + right.size());
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
