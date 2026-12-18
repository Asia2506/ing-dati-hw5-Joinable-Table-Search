package it.uniroma3.idd.joinsearch.lucene;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Analyzer per le celle, composti con i componenti standard di Lucene.
 *
 * <p>Tutti i {@link CustomAnalyzer} partono da KeywordTokenizer: una cella produce al più un token,
 * perché un join confronta valori interi. Una cella nulla non ne produce nessuno.
 */
public final class CellAnalyzers {

    /** Il valore predefinito (256) spezzerebbe in più token le celle lunghe. */
    private static final String MAX_TOKEN_LENGTH = "1000000";

    private static final String NULLS =
            "^(?:[\\p{Pd}\\u2212.?*_\\s]+|n/a|n\\.a\\.|none|null|nil|unknown|tba|tbd|tbc)$";
    private static final String NOTES = "\\[[^\\]]*\\]|\\([^)]*\\)";
    private static final Pattern NOTES_PATTERN = Pattern.compile(NOTES);

    /** Minuscole, spazi e nulli: la pulizia leggera, salvo la normalizzazione Unicode NFKC. */
    public static final Analyzer LIGHT = build(false, false, false);
    /** LIGHT più icone, chiavi di ordinamento, accenti e punteggiatura. */
    public static final Analyzer DEEP = build(true, false, false);
    /** DEEP senza il testo tra parentesi: "Milano (MI)" diventa "milano". */
    public static final Analyzer DEEP_NO_NOTES = build(true, true, false);
    /**
     * DEEP_NO_NOTES senza il testo nascosto di Wikipedia rimasto nelle celle: chiavi di
     * ordinamento "Cognome, NomeNome Cognome" e nomi di file delle icone. Usato dal sistema.
     */
    public static final Analyzer CLEAN = build(true, true, true);
    /** L'analyzer predefinito di Lucene, che divide in parole: termine di confronto. */
    public static final Analyzer WORDS = new StandardAnalyzer();

    private CellAnalyzers() {}

    private static Analyzer build(boolean deep, boolean removeNotes, boolean removeHidden) {
        try {
            CustomAnalyzer.Builder b = CustomAnalyzer.builder()
                    .withTokenizer("keyword", "maxTokenLen", MAX_TOKEN_LENGTH)
                    .addTokenFilter("lowercase");
            replace(b, "[\\p{Cf}]", "");
            replace(b, "[\\s\\p{Z}]+", " ");
            b.addTokenFilter("trim");
            replace(b, NULLS, "");
            if (deep) {
                // "23x15px norway" -> "norway"
                replace(b, "\\b\\d+(?:x\\d+)?px\\b", " ");
                // "wuhan zall !wuhan zall": la parte dopo "!" è una chiave di ordinamento nascosta
                replace(b, "(?<=\\S)\\s+!.*$", "");
                if (removeHidden) {
                    // "file:dagger-14-plain.png konrad czerniak" -> "konrad czerniak"
                    replace(b, "file:\\S+?\\.(?:png|svg|jpe?g|gif)", " ");
                    // Template sortname: "czerniak, konradkonrad czerniak" -> "konrad czerniak"
                    replace(b, "(?<!\\S)([^\\s,][^,]{0,60}), ([^,]{1,60}?)\\2 \\1(?![\\p{L}\\p{N}])", "$2 $1");
                }
                if (removeNotes) {
                    b.whenTerm(t -> hasLetter(NOTES_PATTERN.matcher(t).replaceAll("")))
                            .addTokenFilter("patternReplace", "pattern", NOTES, "replacement", " ", "replace", "all")
                            .endwhen();
                }
                // I valori senza lettere (punteggi, numeri, date) non vanno alterati: "1–2" non è "12".
                b.whenTerm(CellAnalyzers::hasLetter)
                        .addTokenFilter("asciiFolding")
                        .addTokenFilter("patternReplace",
                                "pattern", "\\p{InCombiningDiacriticalMarks}+", "replacement", "", "replace", "all")
                        .addTokenFilter("patternReplace",
                                "pattern", "[^\\p{L}\\p{N}\\p{M}]+", "replacement", " ", "replace", "all")
                        .endwhen();
                replace(b, "\\s+", " ");
                b.addTokenFilter("trim");
            }
            return b.addTokenFilter("length", "min", "1", "max", MAX_TOKEN_LENGTH).build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void replace(CustomAnalyzer.Builder b, String pattern, String replacement) throws IOException {
        b.addTokenFilter("patternReplace", "pattern", pattern, "replacement", replacement, "replace", "all");
    }

    private static boolean hasLetter(CharSequence s) {
        return s.codePoints().anyMatch(Character::isLetter);
    }

    /** I token distinti prodotti da un elenco di celle. */
    public static Set<String> tokens(Analyzer analyzer, List<String> values) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String value : values) {
            try (TokenStream stream = analyzer.tokenStream("values", value)) {
                CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
                stream.reset();
                while (stream.incrementToken()) {
                    tokens.add(term.toString());
                }
                stream.end();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return tokens;
    }
}
