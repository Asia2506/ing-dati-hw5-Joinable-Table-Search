package it.uniroma3.idd.joinsearch;

import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndex;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndexer;
import it.uniroma3.idd.joinsearch.lucene.LuceneMergeListSearcher;
import it.uniroma3.idd.joinsearch.search.MergeListExecution;
import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.SearchResult;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Riga di comando per costruire l'indice e cercare colonne joinabili.
 *
 * <p>{@code search} senza altri argomenti apre una sessione interattiva, adatta alla demo: l'indice
 * resta aperto e i tempi non includono l'avvio della JVM.
 */
public final class SearchCli {

    private static final Path STORE = Path.of("data/derived/tables.bin");
    private static final Path INDEX = Path.of("data/index");
    private static final String HELP = """
            Comandi:
              page <Pagina>          elenca le colonne di una pagina Wikipedia
              column <columnId>      cerca le colonne joinabili con una colonna dell'indice
              outside <columnId>     come column, ma esclude l'intera pagina di partenza
              values <v1; v2; ...>   cerca a partire da valori liberi
              k <n>                  cambia il numero di risultati
              help                   mostra i comandi
              exit                   esce""";

    private final ColumnIndex index;
    private final LuceneMergeListSearcher searcher;
    private final PrintStream out;
    private int k = 10;

    private SearchCli(ColumnIndex index, PrintStream out) {
        this.index = index;
        this.searcher = new LuceneMergeListSearcher(index);
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        String command = args.length == 0 ? "" : args[0];
        switch (command) {
            case "index" -> index(out);
            case "search" -> {
                try (Directory directory = FSDirectory.open(INDEX); ColumnIndex index = new ColumnIndex(directory)) {
                    SearchCli cli = new SearchCli(index, out);
                    if (args.length > 1) {
                        cli.run(String.join(" ", List.of(args).subList(1, args.length)));
                    } else {
                        cli.interactive();
                    }
                }
            }
            default -> out.println("Uso: SearchCli index | search [comando]\n" + HELP);
        }
    }

    private static void index(PrintStream out) throws IOException {
        long t0 = System.nanoTime();
        Files.createDirectories(INDEX);
        try (TableStore.Reader reader = new TableStore.Reader(STORE); Directory directory = FSDirectory.open(INDEX)) {
            ColumnIndexer.build(reader, directory);
        }
        double seconds = (System.nanoTime() - t0) / 1e9;
        try (Directory directory = FSDirectory.open(INDEX); ColumnIndex index = new ColumnIndex(directory);
             Stream<Path> files = Files.list(INDEX)) {
            long bytes = files.mapToLong(f -> f.toFile().length()).sum();
            out.printf(Locale.ROOT, "Indicizzate %d colonne in %.0f s, %.0f MB su disco%n",
                    index.size(), seconds, bytes / 1e6);
        }
    }

    private void interactive() throws IOException {
        out.printf("Indice aperto: %d colonne%n%s%n", index.size(), HELP);
        Scanner in = new Scanner(System.in, System.console() == null ? StandardCharsets.UTF_8 : System.console().charset());
        while (true) {
            out.print("\n> ");
            if (!in.hasNextLine()) {
                return;
            }
            String line = in.nextLine().strip();
            if (line.equals("exit")) {
                return;
            }
            run(line);
        }
    }

    private void run(String line) throws IOException {
        String[] parts = line.split("\\s+", 2);
        String argument = parts.length > 1 ? parts[1].strip() : "";
        switch (parts[0]) {
            case "" -> { }
            case "page" -> page(argument);
            case "column" -> column(argument, false);
            case "outside" -> column(argument, true);
            case "values" -> search(Query.ofValues(List.of(argument.split(";"))));
            case "k" -> {
                if (argument.matches("[1-9]\\d{0,5}")) {
                    k = Integer.parseInt(argument);
                    out.println("k = " + k);
                } else {
                    out.println("k deve essere un intero positivo");
                }
            }
            default -> out.println(HELP);
        }
    }

    private void page(String page) throws IOException {
        List<ColumnIndex.StoredColumn> columns = index.columnsOfPage(page.replace(' ', '_'));
        if (columns.isEmpty()) {
            out.println("Nessuna colonna per la pagina " + page);
        }
        for (ColumnIndex.StoredColumn c : columns) {
            out.printf("%-45s %-22s %5d valori  %s%n", c.set().columnId(), shorten(c.header(), 22),
                    c.set().tokens().size(), preview(c.set().tokens()));
        }
    }

    private void column(String columnId, boolean outsidePage) throws IOException {
        ColumnIndex.StoredColumn column = index.find(columnId);
        if (column == null) {
            out.println("Colonna non trovata: " + columnId);
            return;
        }
        out.printf("Intestazione: %s%n", column.header());
        search(outsidePage ? Query.ofColumnOutsidePage(column.set()) : Query.ofColumn(column.set()));
    }

    private void search(Query query) throws IOException {
        out.printf("Q: %d valori  %s%n", query.tokens().size(), preview(query.tokens()));
        long t0 = System.nanoTime();
        MergeListExecution e = searcher.execute(query, k);
        double ms = (System.nanoTime() - t0) / 1e6;
        int rank = 1;
        for (SearchResult r : e.results()) {
            ColumnIndex.StoredColumn c = index.find(r.columnId());
            Set<String> common = new LinkedHashSet<>(query.tokens());
            common.retainAll(c.set().tokens());
            out.printf(Locale.ROOT, "%3d. overlap %4d (%3.0f%% di Q)  |X| %5d  %-45s [%s]%n       %s%n", rank++, r.overlap(),
                    100.0 * r.overlap() / query.tokens().size(), c.set().tokens().size(), r.columnId(),
                    shorten(c.header(), 30), preview(common));
        }
        out.printf(Locale.ROOT, "%d risultati in %.2f ms: %d posting letti, %d candidati%n",
                e.results().size(), ms, e.postingsRead(), e.candidates());
    }

    private static String preview(Set<String> tokens) {
        return tokens.stream().limit(6).map(t -> shorten(t, 24))
                .collect(Collectors.joining(", ", "{", tokens.size() > 6 ? ", ...}" : "}"));
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "\u2026";
    }
}
