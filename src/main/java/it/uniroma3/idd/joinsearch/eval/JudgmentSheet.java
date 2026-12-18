package it.uniroma3.idd.joinsearch.eval;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.data.Tokenization;
import it.uniroma3.idd.joinsearch.lucene.ColumnIndex;
import it.uniroma3.idd.joinsearch.lucene.LuceneMergeListSearcher;
import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.SearchResult;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Prepara il controllo manuale di E2: coppie (query, risultato) da giudicare a mano.
 *
 * <p>Due gruppi di query: "linked", estratte da quelle di E2, e "any", colonne qualsiasi con almeno 5
 * valori ({@link #ANY_QUERIES}), che la ground truth automatica non copre. Le etichette automatiche finiscono in un file
 * separato, da aprire solo dopo aver giudicato.
 *
 * <p>Uso: {@code JudgmentSheet [tables.bin] [indice] [cartella risultati]}
 */
public final class JudgmentSheet {

    private static final int QUERIES_PER_GROUP = 10;
    private static final int RESULTS_PER_QUERY = 3;
    /**
     * Le query "any", fissate per non cambiare le coppie già giudicate quando cambia la pulizia.
     * Sono state estratte una volta, con campionamento a serbatoio (seme 99) tra le colonne con almeno
     * 5 valori; delle 10 estratte, 8 avevano risultati fuori dalla propria pagina.
     */
    static final List<String> ANY_QUERIES = List.of(
            "1982–83_Mexican_Primera_División_season#4_2#7",
            "Croatian_Second_Football_League#2.1_2#0",
            "List_of_Telugu_films_of_1983#1_2#0",
            "2009_World_Championships_in_Athletics_–_Men's_110_metres_hurdles#5.2_2#0",
            "Mahir_Sağlık#2_2#4",
            "Dion_DiMucci#4.3_3#0",
            "Queer_Lion#2_2#2",
            "Carmarthenshire_County_Council_election,_1999#2.36_2#1");
    private static final long SEED = 99;

    private JudgmentSheet() {}

    public static void main(String[] args) throws Exception {
        Path store = Path.of(args.length > 0 ? args[0] : "data/derived/tables.bin");
        Path indexPath = Path.of(args.length > 1 ? args[1] : "data/index");
        Path folder = Path.of(args.length > 2 ? args[2] : "results/eval");

        List<String> linked = new ArrayList<>(EffectivenessExperiment.sample(store).stream()
                .map(EffectivenessExperiment.Source::columnId).toList());
        Collections.shuffle(linked, new Random(SEED));
        linked = linked.subList(0, QUERIES_PER_GROUP);
        List<String> any = ANY_QUERIES;

        List<String> sheet = new ArrayList<>(List.of("pair,group,query,query_header,query_size,result,result_header,"
                + "result_size,overlap,query_values,result_values,common_values"));
        List<String> labels = new ArrayList<>(List.of("pair,entity_containment"));
        try (Directory directory = FSDirectory.open(indexPath); ColumnIndex index = new ColumnIndex(directory)) {
            LuceneMergeListSearcher searcher = new LuceneMergeListSearcher(index);
            List<String[]> pairs = new ArrayList<>();
            for (String id : linked) {
                addPairs("linked", id, index, searcher, pairs, sheet);
            }
            for (String id : any) {
                addPairs("any", id, index, searcher, pairs, sheet);
            }
            addLabels(store, pairs, labels);
        }
        Files.createDirectories(folder);
        Files.write(folder.resolve("manual_sheet.csv"), sheet);
        Files.write(folder.resolve("manual_entity_labels.csv"), labels);
        System.out.println(sheet.size() - 1 + " coppie da giudicare in " + folder.resolve("manual_sheet.csv"));
    }

    private static void addPairs(String group, String queryId, ColumnIndex index, LuceneMergeListSearcher searcher,
                                 List<String[]> pairs, List<String> sheet) throws IOException {
        ColumnIndex.StoredColumn q = index.find(queryId);
        for (SearchResult r : searcher.search(Query.ofColumnOutsidePage(q.set()), RESULTS_PER_QUERY)) {
            ColumnIndex.StoredColumn x = index.find(r.columnId());
            Set<String> common = new LinkedHashSet<>(q.set().tokens());
            common.retainAll(x.set().tokens());
            pairs.add(new String[] {queryId, r.columnId()});
            sheet.add(String.join(",", "" + pairs.size(), group, quote(queryId), quote(q.header()),
                    "" + q.set().tokens().size(), quote(r.columnId()), quote(x.header()),
                    "" + x.set().tokens().size(), "" + r.overlap(), values(q.set().tokens()),
                    values(x.set().tokens()), values(common)));
        }
    }

    /** Quota di entità della query presenti nel risultato, oppure -1 se la query non ha entità. */
    private static void addLabels(Path store, List<String[]> pairs, List<String> labels) throws IOException {
        Set<String> needed = new HashSet<>();
        pairs.forEach(p -> needed.addAll(List.of(p)));
        Map<String, Set<String>> entities = new HashMap<>();
        try (TableStore.Reader reader = new TableStore.Reader(store)) {
            for (Table t = reader.next(); t != null; t = reader.next()) {
                for (Table.Column c : t.columns()) {
                    if (needed.contains(t.columnId(c))) {
                        entities.put(t.columnId(c), Tokenization.ENTITIES.tokens(t, c));
                    }
                }
            }
        }
        for (int i = 0; i < pairs.size(); i++) {
            Set<String> q = entities.get(pairs.get(i)[0]);
            Set<String> common = new HashSet<>(q);
            common.retainAll(entities.get(pairs.get(i)[1]));
            labels.add(String.format(Locale.ROOT, "%d,%.3f", i + 1, q.isEmpty() ? -1 : (double) common.size() / q.size()));
        }
    }

    private static String values(Set<String> tokens) {
        return quote(tokens.stream().limit(8).map(t -> t.length() > 40 ? t.substring(0, 40) : t)
                .collect(Collectors.joining(" | ")));
    }

    private static String quote(String s) {
        return '"' + s.replace("\"", "\"\"") + '"';
    }
}
