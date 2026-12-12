package it.uniroma3.idd.joinsearch.stats;

import it.uniroma3.idd.joinsearch.data.JsonlReader;
import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableParser;
import it.uniroma3.idd.joinsearch.data.TableStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Analisi completa del dataset: un'unica passata su tables.json produce le statistiche (CSV) e il
 * file compatto usato dalle fasi successive.
 *
 * <p>Il parsing è parallelo; l'aggregazione avviene su un solo thread nell'ordine del file,
 * quindi il risultato è deterministico.
 *
 * <p>Uso: {@code DatasetStats [tables.json] [cartella CSV] [file compatto]}
 */
public final class DatasetStats {

    private static final int BATCH_BYTES = 8 << 20;
    private static final int LUCENE_MAX_TERM_BYTES = 32766;
    /** Soglie usate anche in Fase 4 per scegliere le query. */
    private static final int MIN_QUERY_SIZE = 10;
    private static final double MIN_LINK_COVERAGE = 0.8;

    private record Parsed(TableProfile profile, String error) {}

    private final Histogram rows = new Histogram();
    private final Histogram dataRows = new Histogram();
    private final Histogram headerRows = new Histogram();
    private final Histogram cols = new Histogram();
    private final Histogram distinct = new Histogram();
    private final Histogram nullsPerTable = new Histogram();
    private final Histogram missingPerTable = new Histogram();
    private final Histogram keyUniqueness = new Histogram();
    private final Histogram linkCoverage = new Histogram();
    private final Map<String, Long> cellTypes = new TreeMap<>();
    private final Map<String, int[]> frequency = new HashMap<>(1 << 24);
    private final Map<Long, int[]> setCopies = new HashMap<>(1 << 22);
    private final Set<String> ids = new HashSet<>();
    private final Set<String> pages = new HashSet<>();
    private final List<String> errors = new ArrayList<>();

    private long lines;
    private long tables;
    private long emptyTables;
    private long duplicateIds;
    private long dimensionMismatches;
    private long duplicateCoordinates;
    private long dataCells;
    private long emptyCells;
    private long placeholderCells;
    private long missingCells;
    private long linkedCells;
    private long nonNullCells;
    private long numericColumns;
    private long linkRichColumns;
    private long keyColumnOutOfRange;
    private long efficacyQueries;
    private long oversizedTokens;

    public static void main(String[] args) throws Exception {
        Path input = Path.of(args.length > 0 ? args[0] : "data/tables.json");
        Path out = Path.of(args.length > 1 ? args[1] : "results/stats");
        Path store = Path.of(args.length > 2 ? args[2] : "data/derived/tables.bin");
        long t0 = System.nanoTime();
        DatasetStats stats = new DatasetStats();
        stats.run(input, store);
        stats.write(out);
        System.out.printf(Locale.ROOT, "Completato in %.0f s: %d tabelle, %d errori. CSV in %s%n",
                (System.nanoTime() - t0) / 1e9, stats.tables, stats.errors.size(), out);
    }

    void run(Path input, Path store) throws Exception {
        Files.createDirectories(store.toAbsolutePath().getParent());
        // Scrittura su file temporaneo: un'esecuzione interrotta non lascia un file che sembra valido.
        Path tmp = store.resolveSibling(store.getFileName() + ".tmp");
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        TableParser parser = new TableParser();
        Deque<Future<List<Parsed>>> pending = new ArrayDeque<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads);
             JsonlReader reader = new JsonlReader(input);
             TableStore.Writer writer = new TableStore.Writer(tmp)) {
            while (true) {
                List<byte[]> batch = nextBatch(reader);
                if (!batch.isEmpty()) {
                    pending.add(pool.submit(() -> parse(parser, batch)));
                }
                while (!pending.isEmpty() && (batch.isEmpty() || pending.size() > 2 * threads)) {
                    for (Parsed p : pending.remove().get()) {
                        accept(p, writer);
                    }
                }
                if (batch.isEmpty()) {
                    break;
                }
            }
        }
        Files.move(tmp, store, StandardCopyOption.REPLACE_EXISTING);
    }

    private static List<byte[]> nextBatch(JsonlReader reader) throws IOException {
        List<byte[]> batch = new ArrayList<>();
        int size = 0;
        byte[] line;
        while (size < BATCH_BYTES && (line = reader.next()) != null) {
            batch.add(line);
            size += line.length + 1;
        }
        return batch;
    }

    private static List<Parsed> parse(TableParser parser, List<byte[]> batch) {
        List<Parsed> out = new ArrayList<>(batch.size());
        for (byte[] line : batch) {
            try {
                out.add(new Parsed(TableProfile.of(parser.parse(line)), null));
            } catch (IOException | RuntimeException e) {
                out.add(new Parsed(null, e.toString().lines().findFirst().orElse("errore")));
            }
        }
        return out;
    }

    private void accept(Parsed parsed, TableStore.Writer writer) throws IOException {
        lines++;
        if (parsed.error() != null) {
            errors.add("riga " + lines + ": " + parsed.error());
            return;
        }
        TableProfile p = parsed.profile();
        Table t = p.table();
        writer.write(t);
        tables++;
        if (tables % 50_000 == 0) {
            System.out.println("  " + tables + " tabelle");
        }
        if (!ids.add(t.id())) {
            duplicateIds++;
        }
        pages.add(t.page());
        if (t.columns().isEmpty()) {
            emptyTables++;
        }
        dimensionMismatches += p.dimensionMismatch() ? 1 : 0;
        duplicateCoordinates += p.duplicateCoordinates();
        rows.add(t.rows());
        dataRows.add(t.dataRows());
        headerRows.add(t.headerRows());
        cols.add(t.columns().size());
        nullsPerTable.add(p.emptyCells() + p.placeholderCells());
        missingPerTable.add(p.missingCells());
        dataCells += p.dataCells();
        emptyCells += p.emptyCells();
        placeholderCells += p.placeholderCells();
        missingCells += p.missingCells();
        p.cellTypes().forEach((k, v) -> cellTypes.merge(k, (long) v, Long::sum));
        if (t.keyColumn() < 0 || t.keyColumn() >= t.columns().size()) {
            keyColumnOutOfRange++;
        }
        for (TableProfile.ColumnProfile c : p.columns()) {
            accept(c, c.index() == t.keyColumn());
        }
    }

    private void accept(TableProfile.ColumnProfile c, boolean key) {
        int size = c.set().size();
        distinct.add(size);
        nonNullCells += c.nonNullCells();
        linkedCells += c.linkedCells();
        if (size == 0) {
            return;
        }
        numericColumns += c.numeric() ? 1 : 0;
        double coverage = (double) c.linkedCells() / c.nonNullCells();
        linkCoverage.add((int) (100 * coverage));
        linkRichColumns += coverage >= MIN_LINK_COVERAGE ? 1 : 0;
        if (key) {
            keyUniqueness.add((int) (100L * size / c.nonNullCells()));
            efficacyQueries += coverage >= MIN_LINK_COVERAGE && size >= MIN_QUERY_SIZE ? 1 : 0;
        }
        long signature = size;
        for (String token : c.set()) {
            frequency.computeIfAbsent(token, k -> new int[1])[0]++;
            signature += hash64(token);
        }
        setCopies.computeIfAbsent(signature, k -> new int[1])[0]++;
    }

    /** Hash a 64 bit (FNV-1a più rimescolamento); la somma sui token non dipende dall'ordine. */
    private static long hash64(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h = (h ^ s.charAt(i)) * 0x100000001b3L;
        }
        h = (h ^ (h >>> 30)) * 0xbf58476d1ce4e5b9L;
        h = (h ^ (h >>> 27)) * 0x94d049bb133111ebL;
        return h ^ (h >>> 31);
    }

    private void write(Path out) throws IOException {
        Files.createDirectories(out);
        rows.writeCsv(out.resolve("rows_per_table.csv"), "rows", "tables");
        dataRows.writeCsv(out.resolve("data_rows_per_table.csv"), "data_rows", "tables");
        headerRows.writeCsv(out.resolve("header_rows_per_table.csv"), "header_rows", "tables");
        cols.writeCsv(out.resolve("columns_per_table.csv"), "columns", "tables");
        nullsPerTable.writeCsv(out.resolve("nulls_per_table.csv"), "nulls", "tables");
        distinct.writeCsv(out.resolve("distinct_per_column.csv"), "distinct_values", "columns");
        keyUniqueness.writeCsv(out.resolve("key_uniqueness.csv"), "uniqueness_percent", "key_columns");
        linkCoverage.writeCsv(out.resolve("link_coverage.csv"), "linked_percent", "columns");

        Histogram tokenFrequency = new Histogram();
        long singletons = 0;
        // Costo totale se ogni colonna fosse usata come query: ogni token è letto f volte, f posting alla volta.
        double allQueriesPostings = 0;
        for (Map.Entry<String, int[]> e : frequency.entrySet()) {
            int f = e.getValue()[0];
            tokenFrequency.add(f);
            singletons += f == 1 ? 1 : 0;
            allQueriesPostings += (double) f * f;
            if (e.getKey().length() > LUCENE_MAX_TERM_BYTES / 3
                    && e.getKey().getBytes(StandardCharsets.UTF_8).length > LUCENE_MAX_TERM_BYTES) {
                oversizedTokens++;
            }
        }
        tokenFrequency.writeCsv(out.resolve("token_frequency.csv"), "posting_list_length", "tokens");

        List<String> top = new ArrayList<>(List.of("token,posting_list_length"));
        frequency.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, int[]>>comparingInt(e -> -e.getValue()[0])
                        .thenComparing(Map.Entry::getKey))
                .limit(50)
                .forEach(e -> top.add('"' + e.getKey().replace("\"", "\"\"") + "\"," + e.getValue()[0]));
        Files.write(out.resolve("top_tokens.csv"), top);

        List<String> types = new ArrayList<>(List.of("type,cells"));
        cellTypes.forEach((k, v) -> types.add(k + "," + v));
        Files.write(out.resolve("cell_types.csv"), types);
        Path errorFile = out.resolve("parse_errors.txt");
        if (errors.isEmpty()) {
            Files.deleteIfExists(errorFile);
        } else {
            Files.write(errorFile, errors);
        }

        long nonEmpty = distinct.atLeast(1);
        long duplicated = setCopies.values().stream().mapToLong(c -> c[0]).filter(c -> c > 1).sum();
        List<String> s = new ArrayList<>(List.of("metric,value"));
        metric(s, "lines", lines);
        metric(s, "parse_errors", errors.size());
        metric(s, "tables", tables);
        metric(s, "tables_without_cells", emptyTables);
        metric(s, "duplicate_table_ids", duplicateIds);
        metric(s, "pages", pages.size());
        metric(s, "dimension_mismatches", dimensionMismatches);
        metric(s, "duplicate_coordinates", duplicateCoordinates);
        describe(s, "rows_per_table", rows);
        describe(s, "data_rows_per_table", dataRows);
        describe(s, "header_rows_per_table", headerRows);
        describe(s, "columns_per_table", cols);
        describe(s, "nulls_per_table", nullsPerTable);
        describe(s, "missing_cells_per_table", missingPerTable);
        metric(s, "data_cells", dataCells);
        metric(s, "empty_cells", emptyCells);
        metric(s, "placeholder_cells", placeholderCells);
        metric(s, "non_null_cells", nonNullCells);
        metric(s, "missing_cells", missingCells);
        metric(s, "null_ratio", (double) (emptyCells + placeholderCells) / dataCells);
        metric(s, "linked_cell_ratio", (double) linkedCells / nonNullCells);
        metric(s, "columns", distinct.total());
        metric(s, "non_empty_columns", nonEmpty);
        describe(s, "distinct_per_column", distinct);
        metric(s, "columns_with_1_distinct", nonEmpty - distinct.atLeast(2));
        metric(s, "columns_with_10_or_more_distinct", distinct.atLeast(10));
        metric(s, "numeric_column_ratio", (double) numericColumns / nonEmpty);
        metric(s, "distinct_sets", setCopies.size());
        metric(s, "columns_with_an_identical_copy", duplicated);
        metric(s, "key_column_out_of_range", keyColumnOutOfRange);
        describe(s, "key_uniqueness_percent", keyUniqueness);
        metric(s, "link_rich_columns", linkRichColumns);
        metric(s, "efficacy_query_candidates", efficacyQueries);
        metric(s, "distinct_tokens", frequency.size());
        metric(s, "total_postings", distinct.sum());
        metric(s, "singleton_token_ratio", (double) singletons / frequency.size());
        describe(s, "posting_list_length", tokenFrequency);
        metric(s, "mean_postings_read_per_query", allQueriesPostings / nonEmpty);
        metric(s, "tokens_over_lucene_limit", oversizedTokens);
        Files.write(out.resolve("summary.csv"), s);
        s.forEach(System.out::println);
    }

    private static void describe(List<String> out, String name, Histogram h) {
        metric(out, name + "_mean", h.mean());
        for (int p : Arrays.asList(25, 50, 75, 95, 99)) {
            metric(out, name + "_p" + p, h.percentile(p / 100.0));
        }
        metric(out, name + "_max", h.max());
    }

    private static void metric(List<String> out, String name, double value) {
        out.add(name + "," + String.format(Locale.ROOT, "%.4f", value));
    }

    private static void metric(List<String> out, String name, long value) {
        out.add(name + "," + value);
    }
}
