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
import it.uniroma3.idd.joinsearch.search.SearchResult;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Esperimento E1: sul dataset reale, MergeList restituisce gli stessi top-k del calcolo esatto?
 *
 * <p>L'oracolo legge le tabelle dal file compatto, non dall'indice: il confronto copre quindi anche
 * l'indicizzazione.
 *
 * <p>Uso: {@code ExactnessExperiment [tables.bin] [indice] [CSV]}
 */
public final class ExactnessExperiment {

    private static final int PER_STRATUM = 40;
    private static final int K = 10;
    private static final long SEED = 20261213;
    private static final int CHUNK_TABLES = 5000;

    private ExactnessExperiment() {}

    public static void main(String[] args) throws Exception {
        Path store = Path.of(args.length > 0 ? args[0] : "data/derived/tables.bin");
        Path indexPath = Path.of(args.length > 1 ? args[1] : "data/index");
        Path out = Path.of(args.length > 2 ? args[2] : "results/eval/e1_exactness.csv");

        List<QuerySampler.Sampled> sample = QuerySampler.sample(store, PER_STRATUM, SEED);
        List<Query> queries = sample.stream().map(s -> Query.ofColumn(s.column())).toList();
        System.out.println(queries.size() + " query campionate, calcolo esatto in corso");
        List<List<SearchResult>> expected = bruteForce(store, queries);

        List<String> csv = new ArrayList<>(List.of("stratum,query_size,k,results,best_overlap,kth_overlap,"
                + "postings_read,candidates,mergelist_equal,boolean_equal"));
        int mergeListEqual = 0;
        int booleanEqual = 0;
        try (Directory directory = FSDirectory.open(indexPath); ColumnIndex index = new ColumnIndex(directory)) {
            LuceneMergeListSearcher mergeList = new LuceneMergeListSearcher(index);
            LuceneBooleanSearcher bool = new LuceneBooleanSearcher(index);
            for (int i = 0; i < queries.size(); i++) {
                List<SearchResult> exact = expected.get(i);
                MergeListExecution found = mergeList.execute(queries.get(i), K);
                boolean m = exact.equals(found.results());
                boolean b = exact.equals(bool.search(queries.get(i), K));
                mergeListEqual += m ? 1 : 0;
                booleanEqual += b ? 1 : 0;
                csv.add(String.join(",", sample.get(i).stratum().toString(),
                        "" + queries.get(i).tokens().size(), "" + K, "" + exact.size(),
                        "" + (exact.isEmpty() ? 0 : exact.getFirst().overlap()),
                        "" + (exact.isEmpty() ? 0 : exact.getLast().overlap()),
                        "" + found.postingsRead(), "" + found.candidates(), "" + m, "" + b));
            }
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, csv);
        System.out.printf("Identiche al calcolo esatto: MergeList %d/%d, BooleanQuery %d/%d%n",
                mergeListEqual, queries.size(), booleanEqual, queries.size());
        if (mergeListEqual < queries.size() || booleanEqual < queries.size()) {
            System.exit(1);
        }
    }

    /**
     * Calcolo esatto a blocchi: i top-k dell'unione sono i top-k dell'unione dei top-k di ciascun
     * blocco, quindi non serve tenere in memoria l'intera collezione.
     */
    static List<List<SearchResult>> bruteForce(Path store, List<Query> queries) throws Exception {
        List<List<SearchResult>> best = new ArrayList<>();
        queries.forEach(q -> best.add(new ArrayList<>()));
        int threads = Runtime.getRuntime().availableProcessors();
        Deque<Future<List<List<SearchResult>>>> pending = new ArrayDeque<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads);
             TableStore.Reader reader = new TableStore.Reader(store)) {
            boolean more = true;
            while (more) {
                List<Table> chunk = nextChunk(reader);
                more = !chunk.isEmpty();
                if (more) {
                    pending.add(pool.submit(() -> searchChunk(chunk, queries)));
                }
                while (!pending.isEmpty() && (!more || pending.size() > threads)) {
                    List<List<SearchResult>> partial = pending.remove().get();
                    for (int i = 0; i < queries.size(); i++) {
                        List<SearchResult> merged = best.get(i);
                        merged.addAll(partial.get(i));
                        merged.sort(SearchResult.ORDER);
                        if (merged.size() > K) {
                            merged.subList(K, merged.size()).clear();
                        }
                    }
                }
            }
        }
        return best;
    }

    private static List<Table> nextChunk(TableStore.Reader reader) throws IOException {
        List<Table> chunk = new ArrayList<>(CHUNK_TABLES);
        Table t;
        while (chunk.size() < CHUNK_TABLES && (t = reader.next()) != null) {
            chunk.add(t);
        }
        return chunk;
    }

    private static List<List<SearchResult>> searchChunk(List<Table> tables, List<Query> queries) {
        List<ColumnSet> sets = new ArrayList<>();
        tables.forEach(t -> sets.addAll(ColumnSet.of(t)));
        BruteForceSearcher oracle = new BruteForceSearcher(sets);
        return queries.stream().map(q -> oracle.search(q, K)).toList();
    }
}
