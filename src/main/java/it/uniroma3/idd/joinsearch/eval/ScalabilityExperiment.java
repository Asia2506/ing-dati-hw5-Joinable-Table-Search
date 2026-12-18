package it.uniroma3.idd.joinsearch.eval;

import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.data.Tokenization;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndex;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndexer;
import it.uniroma3.idd.joinsearch.lucene.LuceneMergeListSearcher;
import it.uniroma3.idd.joinsearch.search.Query;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Esperimento E5: come crescono indice e latenza con la dimensione della collezione?
 *
 * <p>Si indicizzano il 10, 25, 50 e 100% delle tabelle, scelte con un hash dell'id: ogni campione
 * contiene i precedenti. Le query sono sempre le stesse e il protocollo è quello di E4.
 *
 * <p>Uso: {@code ScalabilityExperiment [tables.bin] [cartella indici] [CSV]}
 */
public final class ScalabilityExperiment {

    private static final int[] PERCENTAGES = {10, 25, 50, 100};
    private static final int PER_STRATUM = 100;
    private static final int K = 10;
    private static final long SEED = 7;
    private static final Pattern ALL_FILES = Pattern.compile("");
    private static final Pattern INVERTED_INDEX = Pattern.compile("\\.(doc|tim|tip|tmd|psm)$");

    private ScalabilityExperiment() {}

    public static void main(String[] args) throws Exception {
        Path store = Path.of(args.length > 0 ? args[0] : "data/derived/tables.bin");
        Path indexes = Path.of(args.length > 1 ? args[1] : "data/eval-indexes");
        Path out = Path.of(args.length > 2 ? args[2] : "results/eval/e5_scalability.csv");

        List<Query> queries = QuerySampler.sample(store, PER_STRATUM, SEED).stream()
                .map(s -> Query.ofColumn(s.column())).toList();
        List<String> csv = new ArrayList<>(List.of("percent,columns,build_seconds,total_mb,inverted_index_mb,"
                + "postings_mean,latency_p50_us,latency_mean_us,latency_p95_us"));
        for (int percent : PERCENTAGES) {
            Path path = indexes.resolve("sample-" + percent);
            Files.createDirectories(path);
            long t0 = System.nanoTime();
            try (TableStore.Reader reader = new TableStore.Reader(store); Directory directory = FSDirectory.open(path)) {
                ColumnIndexer.build(reader, directory, Tokenization.SYSTEM, t -> bucket(t.id()) < percent);
            }
            double seconds = (System.nanoTime() - t0) / 1e9;
            try (Directory directory = FSDirectory.open(path); ColumnIndex index = new ColumnIndex(directory)) {
                LuceneMergeListSearcher searcher = new LuceneMergeListSearcher(index);
                double postings = 0;
                for (Query q : queries) {
                    postings += searcher.execute(q, K).postingsRead();
                }
                double[] latency = LatencyExperiment.measure(searcher, queries, K, 5);
                Arrays.sort(latency);
                csv.add(String.format(Locale.ROOT, "%d,%d,%.1f,%.1f,%.1f,%.0f,%.1f,%.1f,%.1f", percent, index.size(),
                        seconds, megabytes(path, ALL_FILES), megabytes(path, INVERTED_INDEX),
                        postings / queries.size(), LatencyExperiment.median(latency),
                        Arrays.stream(latency).average().orElse(0),
                        latency[(int) Math.ceil(0.95 * latency.length) - 1]));
                System.out.println(csv.getLast());
            }
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, csv);
        System.out.println("Risultati in " + out);
    }

    /** Numero pseudocasuale da 0 a 99 che dipende solo dall'id della tabella. */
    static int bucket(String tableId) {
        int h = tableId.hashCode() * 0x9E3779B9;
        return Math.floorMod(h ^ (h >>> 15), 100);
    }

    private static double megabytes(Path path, Pattern names) throws IOException {
        try (Stream<Path> files = Files.list(path)) {
            return files.filter(f -> names.matcher(f.getFileName().toString()).find())
                    .mapToLong(f -> f.toFile().length()).sum() / 1e6;
        }
    }
}
