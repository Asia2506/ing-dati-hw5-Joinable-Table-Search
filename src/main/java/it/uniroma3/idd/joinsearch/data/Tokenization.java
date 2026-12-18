package it.uniroma3.idd.joinsearch.data;

import it.uniroma3.idd.joinsearch.lucene.CellAnalyzers;
import org.apache.lucene.analysis.Analyzer;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** I modi di trasformare una colonna in un insieme di token confrontati negli esperimenti. */
public enum Tokenization {

    /** Testo originale: sono escluse solo le celle vuote. */
    RAW,
    /** Valori normalizzati, ma i segnaposto come "—" o "n/a" restano token. */
    WITH_PLACEHOLDERS,
    /** Pulizia leggera: minuscole, spazi e Unicode uniformati, nulli e segnaposto esclusi. */
    STANDARD,
    /** Come STANDARD, senza i valori ripetuti dalla cella a sinistra (celle unite con colspan). */
    NO_SPANS,
    /** Come STANDARD, senza i residui delle icone: "23x15px Norway" diventa "norway". */
    NO_ICONS,
    /** {@link CellAnalyzers#LIGHT}: la pulizia leggera espressa con i componenti di Lucene. */
    ANALYZER_LIGHT,
    /** {@link CellAnalyzers#DEEP}: toglie anche icone, accenti e punteggiatura. */
    ANALYZER_DEEP,
    /** {@link CellAnalyzers#DEEP_NO_NOTES}: come ANALYZER_DEEP, senza il testo tra parentesi. */
    ANALYZER_DEEP_NO_NOTES,
    /** {@link CellAnalyzers#CLEAN}: come ANALYZER_DEEP_NO_NOTES, senza il testo nascosto di Wikipedia. Usata dal sistema. */
    ANALYZER_CLEAN,
    /** {@link CellAnalyzers#WORDS}: StandardAnalyzer, un token per ogni parola. */
    ANALYZER_WORDS,
    /** Le entità Wikipedia linkate invece dei testi: servono solo a costruire la ground truth. */
    ENTITIES;

    /** La configurazione del sistema, scelta in base a E3: vale per l'indice e per le query. */
    public static final Tokenization SYSTEM = ANALYZER_CLEAN;

    private static final Pattern ICON = Pattern.compile("\\b\\d+x\\d+px\\b|\\b\\d+px\\b");
    private static final Pattern SERVICE_PAGE =
            Pattern.compile("(special|template|category|file|image|help|wikipedia|portal):.*");

    public Set<String> tokens(Table table, Table.Column column) {
        Analyzer analyzer = analyzer();
        return analyzer != null ? CellAnalyzers.tokens(analyzer, column.values()) : cellByCell(table, column);
    }

    /** L'analyzer Lucene della variante, oppure null per le varianti che trattano le celle una per una. */
    public Analyzer analyzer() {
        return switch (this) {
            case ANALYZER_LIGHT -> CellAnalyzers.LIGHT;
            case ANALYZER_DEEP -> CellAnalyzers.DEEP;
            case ANALYZER_DEEP_NO_NOTES -> CellAnalyzers.DEEP_NO_NOTES;
            case ANALYZER_CLEAN -> CellAnalyzers.CLEAN;
            case ANALYZER_WORDS -> CellAnalyzers.WORDS;
            default -> null;
        };
    }

    private Set<String> cellByCell(Table table, Table.Column column) {
        Set<String> tokens = new LinkedHashSet<>();
        for (int i = 0; i < column.values().size(); i++) {
            String text = column.values().get(i);
            String normalized = ValueNormalizer.normalize(text);
            String token = switch (this) {
                case RAW -> normalized.isEmpty() ? "" : text;
                case WITH_PLACEHOLDERS -> normalized;
                case STANDARD -> orEmpty(normalized);
                case NO_SPANS -> repeatsLeftCell(table, column, i) ? "" : orEmpty(normalized);
                case NO_ICONS -> orEmpty(ValueNormalizer.normalize(ICON.matcher(normalized).replaceAll(" ")));
                case ENTITIES -> ValueNormalizer.isNull(normalized) ? "" : entity(column.links().get(i));
                default -> throw new IllegalStateException("Variante basata su analyzer: " + this);
            };
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static String orEmpty(String normalized) {
        return ValueNormalizer.isNull(normalized) ? "" : normalized;
    }

    /**
     * L'entità di una cella con un unico link, altrimenti stringa vuota. Con più link ("atleta,
     * nazione") non è possibile stabilire quale sia l'entità rappresentata dalla cella.
     */
    public static String entity(List<String> links) {
        if (links.size() != 1) {
            return "";
        }
        String title = links.getFirst();
        int fragment = title.indexOf('#');
        if (fragment >= 0) {
            title = title.substring(0, fragment);
        }
        try {
            title = URLDecoder.decode(title.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // Un "%" che non introduce una codifica fa parte del titolo.
        }
        title = title.replace('_', ' ').strip().toLowerCase(Locale.ROOT);
        return SERVICE_PAGE.matcher(title).matches() ? "" : title;
    }

    /**
     * Il dataset non segnala i colspan: si riconoscono da testo e link identici alla cella a
     * sinistra. Le righe sono allineabili solo se entrambe le colonne sono complete.
     */
    private static boolean repeatsLeftCell(Table table, Table.Column column, int i) {
        if (column.index() == 0) {
            return false;
        }
        Table.Column left = table.columns().get(column.index() - 1);
        return column.values().size() == table.dataRows() && left.values().size() == table.dataRows()
                && column.values().get(i).equals(left.values().get(i))
                && column.links().get(i).equals(left.links().get(i));
    }
}
