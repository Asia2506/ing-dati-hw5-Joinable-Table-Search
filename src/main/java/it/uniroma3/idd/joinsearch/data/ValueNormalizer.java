package it.uniroma3.idd.joinsearch.data;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Dal testo di una cella al token di join: il valore intero, con normalizzazione leggera
 * (Unicode NFKC, minuscole, spazi). Punteggiatura e accenti sono conservati.
 */
public final class ValueNormalizer {

    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\p{Cc}&&[^\\t\\n\\r]]");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    /** Solo trattini, punti, asterischi o punti interrogativi: "—", "- -", "...", "??". */
    private static final Pattern FILLER = Pattern.compile("[\\p{Pd}\\u2212.?*_ ]+");
    /** "na" è escluso di proposito: può essere un valore vero (sodio, Nord America, Namibia). */
    private static final Set<String> NULL_WORDS =
            Set.of("n/a", "n.a.", "none", "null", "nil", "unknown", "tba", "tbd", "tbc");

    private ValueNormalizer() {}

    /** Restituisce il valore normalizzato, eventualmente vuoto. */
    public static String normalize(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC);
        s = INVISIBLE.matcher(s).replaceAll("");
        s = SPACES.matcher(s).replaceAll(" ").strip();
        return s.toLowerCase(Locale.ROOT);
    }

    /** Vero per i segnaposto che indicano un valore mancante; si applica a valori normalizzati. */
    public static boolean isPlaceholder(String normalized) {
        return !normalized.isEmpty()
                && (NULL_WORDS.contains(normalized) || FILLER.matcher(normalized).matches());
    }

    public static boolean isNull(String normalized) {
        return normalized.isEmpty() || isPlaceholder(normalized);
    }

    /** L'insieme X associato a una colonna: valori distinti, normalizzati e non nulli. */
    public static Set<String> toSet(List<String> values) {
        Set<String> set = new LinkedHashSet<>();
        for (String v : values) {
            String n = normalize(v);
            if (!isNull(n)) {
                set.add(n);
            }
        }
        return set;
    }
}
