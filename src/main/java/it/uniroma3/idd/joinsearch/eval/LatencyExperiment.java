package it.uniroma3.idd.joinsearch.eval;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndex;
import it.uniroma3.idd.joinsearch.lucene.LuceneBooleanSearcher;
import it.uniroma3.idd.joinsearch.lucene.LuceneMergeListSearcher;
import it.uniroma3.idd.joinsearch.search.BruteForceSearcher;
import it.uniroma3.idd.joinsearch.search.ColumnSet;
import it.uniroma3.idd.joinsearch.search.MergeListExecution;
import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.TopKOverlapSearcher;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Esperimenti E4 (costo della query) ed E6 (confronto tra algoritmi).
 *
 * <p>Protocollo: un solo thread, indice già nella cache del sistema operativo, un giro completo di
 * riscaldamento, poi 5 ripetizioni di tutte le query in ordine casuale. Per ogni query si riporta la
 * mediana. La brute force, molto più lenta, è misurata una volta su una query ogni 10.
 *
 * <p>Uso: {@code LatencyExperiment [tables.bin] [indice] [CSV]}
 */
public final class LatencyExperiment {

    private static final int PER_STRATUM = 200;
    private static final int BRUTE_FORCE_STEP = 10;
    private static final int[] KS = {1, 10, 100};
    private static final int REPETITIONS = 5;
    private static final long SEED = 42;

    private LatencyExperiment() {}

    public static void main(String[] args) throws Exception {
        Path store = Path.of(args.length > 0 ? args[0] : "data/derived/tables.bin");
        Path indexPath = Path.of(args.length > 1 ? args[1] : "data/index");
        Path out = Path.of(args.length > 2 ? args[2] : "results/eval/e4_e6_latency.csv");

        List<QuerySampler.Sampled> sample = QuerySampler.sample(store, PER_STRATUM, SEED);
        List<Query> queries = sample.stream().map(s -> Query.ofColumn(s.column())).toList();
        List<String> csv = new ArrayList<>(List.of(
                "algorithm,k,stratum,query_id,query_size,postings_read,candidates,latency_us"));
        try (Directory directory = FSDirectory.open(indexPath); ColumnIndex index = new ColumnIndex(directory)) {
            LuceneMergeListSearcher mergeList = new LuceneMergeListSearcher(index);
            List<MergeListExecution> costs = new ArrayList<>();
            for (Query q : queries) {
                costs.add(mergeList.execute(q, 1));
            }
            Map<String, TopKOverlapSearcher> algorithms = new LinkedHashMap<>();
            algorithms.put("MergeList", mergeList);
            algorithms.put("BooleanQuery", new LuceneBooleanSearcher(index));
            for (Map.Entry<String, TopKOverlapSearcher> a : algorithms.entrySet()) {
                for (int k : KS) {
                    double[] latency = measure(a.getValue(), queries, k, REPETITIONS);
                    for (int i = 0; i < queries.size(); i++) {
                        csv.add(row(a.getKey(), k, sample.get(i), i, costs.get(i), latency[i]));
                    }
                    System.out.printf(Locale.ROOT, "%s k=%d: mediana %.0f us%n", a.getKey(), k, median(latency));
                }
            }
            TopKOverlapSearcher bruteForce = new BruteForceSearcher(load(store));
            List<Double> slow = new ArrayList<>();
            for (int i = 0; i < queries.size(); i += BRUTE_FORCE_STEP) {
                long t0 = System.nanoTime();
                bruteForce.search(queries.get(i), 10);
                double latency = (System.nanoTime() - t0) / 1e3;
                slow.add(latency);
                csv.add(row("BruteForce", 10, sample.get(i), i, costs.get(i), latency));
            }
            System.out.printf(Locale.ROOT, "BruteForce k=10: mediana %.0f us%n",
                    median(slow.stream().mapToDouble(Double::doubleValue).toArray()));
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, csv);
        System.out.println("Risultati in " + out);
    }

    /** Latenza mediana di ogni query in microsecondi. */
    static double[] measure(TopKOverlapSearcher searcher, List<Query> queries, int k, int repetitions)
            throws IOException {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < queries.size(); i++) {
            order.add(i);
        }
        Random random = new Random(SEED);
        double[][] times = new double[queries.size()][repetitions];
        for (int round = -1; round < repetitions; round++) {
            Collections.shuffle(order, random);
            for (int i : order) {
                long t0 = System.nanoTime();
                searcher.search(queries.get(i), k);
                double elapsed = (System.nanoTime() - t0) / 1e3;
                if (round >= 0) {
                    times[i][round] = elapsed;
                }
            }
        }
        return Arrays.stream(times).mapToDouble(LatencyExperiment::median).toArray();
    }

    static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int n = sorted.length;
        return n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2;
    }

    private static String row(String algorithm, int k, QuerySampler.Sampled s, int id, MergeListExecution cost,
                              double latency) {
        return String.format(Locale.ROOT, "%s,%d,%s,%d,%d,%d,%d,%.1f", algorithm, k, s.stratum(), id,
                s.column().tokens().size(), cost.postingsRead(), cost.candidates(), latency);
    }

    /** L'intera collezione in memoria. Le stringhe uguali sono condivise per contenere l'occupazione. */
    private static List<ColumnSet> load(Path store) throws IOException {
        Map<String, String> shared = new HashMap<>(1 << 24);
        List<ColumnSet> sets = new ArrayList<>();
        try (TableStore.Reader reader = new TableStore.Reader(store)) {
            for (Table t = reader.next(); t != null; t = reader.next()) {
                for (ColumnSet c : ColumnSet.of(t)) {
                    Set<String> tokens = LinkedHashSet.newLinkedHashSet(c.tokens().size());
                    for (String token : c.tokens()) {
                        String previous = shared.putIfAbsent(token, token);
                        tokens.add(previous == null ? token : previous);
                    }
                    sets.add(new ColumnSet(c.columnId(), c.tableId(), c.page(), tokens));
                }
            }
        }
        return sets;
    }
}
