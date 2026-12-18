package it.uniroma3.idd.joinsearch.eval;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.data.Tokenization;
import it.uniroma3.idd.joinsearch.data.ValueNormalizer;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndex;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndexer;
import it.uniroma3.idd.joinsearch.lucene.LuceneMergeListSearcher;
import it.uniroma3.idd.joinsearch.search.MergeListExecution;
import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.SearchResult;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Esperimenti E2 (efficacia) ed E3 (ablazione della pulizia dei dati).
 *
 * <p><b>Ground truth.</b> Molte celle hanno un link a Wikipedia che identifica l'entità a prescindere
 * dal testo. E(X) è l'insieme delle entità di una colonna. Y è rilevante per Q se contiene almeno
 * una quota τ delle sue entità: |E(Q) ∩ E(Y)| / |E(Q)| ≥ τ. Le entità non sono mai viste
 * dall'algoritmo, che confronta solo i testi.
 *
 * <p><b>Query.</b> Colonne chiave con almeno 10 valori e 10 entità distinte, e almeno l'80% delle
 * celle non nulle con un unico link. L'intera pagina della query è esclusa dai risultati.
 *
 * <p>Uso: {@code EffectivenessExperiment [tables.bin] [cartella indici] [CSV]}
 */
public final class EffectivenessExperiment {

    private static final int MIN_SIZE = 10;
    private static final double MIN_COVERAGE = 0.8;
    private static final int QUERIES = 500;
    private static final long SEED = 20261213;
    /** Secondo campione, usato solo per confermare le conclusioni su query mai viste. */
    private static final long CHECK_SEED = 31337;
    private static final int[] CUTOFFS = {1, 5, 10, 20};
    private static final int DEPTH = 20;
    private static final double[] THRESHOLDS = {0.3, 0.5, 0.8};
    private static final int REPETITIONS = 5;

    record Source(Table table, Table.Column column) {
        String columnId() {
            return table.columnId(column);
        }

        Query query(Tokenization tokenization) {
            return new Query(tokenization.tokens(table, column), table.id(), table.page());
        }
    }

    private EffectivenessExperiment() {}

    public static void main(String[] args) throws Exception {
        Path store = Path.of(args.length > 0 ? args[0] : "data/derived/tables.bin");
        Path indexes = Path.of(args.length > 1 ? args[1] : "data/eval-indexes");
        Path out = Path.of(args.length > 2 ? args[2] : "results/eval/e2_e3_effectiveness.csv");

        Map<String, List<Source>> samples = new LinkedHashMap<>();
        samples.put("main", sample(store, SEED));
        samples.put("check", sample(store, CHECK_SEED));
        Path entities = build(store, indexes, Tokenization.ENTITIES);
        Map<String, List<Map<String, Double>>> containment = new LinkedHashMap<>();
        for (Map.Entry<String, List<Source>> s : samples.entrySet()) {
            containment.put(s.getKey(), groundTruth(entities, s.getValue()));
        }

        List<String> csv = new ArrayList<>(List.of("sample,variant,threshold,query,query_size,relevant,results,candidates,"
                + "postings_read,latency_us,p1,p5,p10,p20,r1,r5,r10,r20,ap20"));
        for (Tokenization variant : Tokenization.values()) {
            if (variant == Tokenization.ENTITIES) {
                continue;
            }
            Path path = build(store, indexes, variant);
            try (Directory directory = FSDirectory.open(path); ColumnIndex index = new ColumnIndex(directory)) {
                LuceneMergeListSearcher searcher = new LuceneMergeListSearcher(index);
                for (Map.Entry<String, List<Source>> s : samples.entrySet()) {
                    evaluate(s.getKey(), variant, searcher, s.getValue(), containment.get(s.getKey()), csv);
                }
            }
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, csv);
        System.out.println("Risultati in " + out);
    }

    /** Le query di E2. */
    static List<Source> sample(Path store) throws IOException {
        return sample(store, SEED);
    }

    private static List<Source> sample(Path store, long seed) throws IOException {
        Random random = new Random(seed);
        List<Source> reservoir = new ArrayList<>();
        long seen = 0;
        try (TableStore.Reader reader = new TableStore.Reader(store)) {
            for (Table t = reader.next(); t != null; t = reader.next()) {
                if (t.keyColumn() < 0 || t.keyColumn() >= t.columns().size()) {
                    continue;
                }
                Table.Column key = t.columns().get(t.keyColumn());
                if (!eligible(t, key)) {
                    continue;
                }
                long position = seen++;
                if (reservoir.size() < QUERIES) {
                    reservoir.add(new Source(t, key));
                } else {
                    long slot = random.nextLong(position + 1);
                    if (slot < QUERIES) {
                        reservoir.set((int) slot, new Source(t, key));
                    }
                }
            }
        }
        System.out.println(seen + " colonne chiave utilizzabili come query");
        return reservoir;
    }

    private static boolean eligible(Table table, Table.Column column) {
        int values = 0;
        int linked = 0;
        for (int i = 0; i < column.values().size(); i++) {
            if (!ValueNormalizer.isNull(ValueNormalizer.normalize(column.values().get(i)))) {
                values++;
                linked += Tokenization.entity(column.links().get(i)).isEmpty() ? 0 : 1;
            }
        }
        return values >= MIN_SIZE && linked >= MIN_COVERAGE * values
                && Tokenization.STANDARD.tokens(table, column).size() >= MIN_SIZE
                && Tokenization.ENTITIES.tokens(table, column).size() >= MIN_SIZE;
    }

    private static Path build(Path store, Path indexes, Tokenization variant) throws IOException {
        Path path = indexes.resolve(variant.name().toLowerCase(Locale.ROOT));
        Files.createDirectories(path);
        long t0 = System.nanoTime();
        try (TableStore.Reader reader = new TableStore.Reader(store); Directory directory = FSDirectory.open(path)) {
            ColumnIndexer.build(reader, directory, variant, t -> true);
        }
        System.out.printf(Locale.ROOT, "Indice %s costruito in %.0f s%n", variant, (System.nanoTime() - t0) / 1e9);
        return path;
    }

    /** Per ogni query, tutte le colonne che raggiungono la soglia minima, con la quota di entità comuni. */
    private static List<Map<String, Double>> groundTruth(Path path, List<Source> sources) throws IOException {
        List<Map<String, Double>> truth = new ArrayList<>();
        try (Directory directory = FSDirectory.open(path); ColumnIndex index = new ColumnIndex(directory)) {
            LuceneMergeListSearcher searcher = new LuceneMergeListSearcher(index);
            for (Source source : sources) {
                Query query = source.query(Tokenization.ENTITIES);
                double size = query.tokens().size();
                Map<String, Double> relevant = new LinkedHashMap<>();
                for (SearchResult r : searcher.search(query, index.size())) {
                    if (r.overlap() / size < THRESHOLDS[0]) {
                        break;
                    }
                    relevant.put(r.columnId(), r.overlap() / size);
                }
                truth.add(relevant);
            }
        }
        return truth;
    }

    private static void evaluate(String sample, Tokenization variant, LuceneMergeListSearcher searcher,
                                 List<Source> sources,
                                 List<Map<String, Double>> containment, List<String> csv) throws IOException {
        List<Query> queries = sources.stream().map(s -> s.query(variant)).toList();
        double[][] times = new double[queries.size()][REPETITIONS];
        List<MergeListExecution> executions = new ArrayList<>();
        for (int round = -1; round < REPETITIONS; round++) {
            for (int i = 0; i < queries.size(); i++) {
                long t0 = System.nanoTime();
                MergeListExecution e = searcher.execute(queries.get(i), DEPTH);
                double elapsed = (System.nanoTime() - t0) / 1e3;
                if (round < 0) {
                    executions.add(e);
                } else {
                    times[i][round] = elapsed;
                }
            }
        }
        for (double threshold : THRESHOLDS) {
            double precision = 0;
            int answerable = 0;
            for (int i = 0; i < queries.size(); i++) {
                Set<String> relevant = new HashSet<>();
                containment.get(i).forEach((id, c) -> {
                    if (c >= threshold) {
                        relevant.add(id);
                    }
                });
                MergeListExecution e = executions.get(i);
                double[] m = metrics(e.results().stream().map(SearchResult::columnId).toList(), relevant);
                Source s = sources.get(i);
                StringBuilder row = new StringBuilder(String.format(Locale.ROOT, "%s,%s,%.1f,\"%s\",%d,%d,%d,%d,%d,%.1f",
                        sample, variant, threshold, s.columnId().replace("\"", "\"\""),
                        queries.get(i).tokens().size(), relevant.size(), e.results().size(), e.candidates(),
                        e.postingsRead(), LatencyExperiment.median(times[i])));
                for (double v : m) {
                    row.append(String.format(Locale.ROOT, ",%.4f", v));
                }
                csv.add(row.toString());
                if (!relevant.isEmpty()) {
                    answerable++;
                    precision += m[2];
                }
            }
            System.out.printf(Locale.ROOT, "%-5s %-22s soglia %.1f: %d query con rilevanti, P@10 %.3f%n",
                    sample, variant, threshold, answerable, precision / answerable);
        }
    }

    /** P@k e Recall@k per ogni taglio, poi AP@20. Con meno di k risultati, P@k divide comunque per k. */
    static double[] metrics(List<String> ranking, Set<String> relevant) {
        double[] out = new double[2 * CUTOFFS.length + 1];
        if (relevant.isEmpty()) {
            return out;
        }
        int hits = 0;
        double ap = 0;
        for (int rank = 1; rank <= DEPTH; rank++) {
            if (rank <= ranking.size() && relevant.contains(ranking.get(rank - 1))) {
                hits++;
                ap += (double) hits / rank;
            }
            int cutoff = Arrays.binarySearch(CUTOFFS, rank);
            if (cutoff >= 0) {
                out[cutoff] = (double) hits / rank;
                out[CUTOFFS.length + cutoff] = (double) hits / relevant.size();
            }
        }
        out[2 * CUTOFFS.length] = ap / Math.min(DEPTH, relevant.size());
        return out;
    }
}
