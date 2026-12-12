package it.uniroma3.idd.joinsearch.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MergeList come nelle slide, con un indice invertito in memoria. È la versione di riferimento,
 * scritta per essere leggibile; quella su Lucene ne replica la logica.
 */
public final class InMemoryMergeList implements TopKOverlapSearcher {

    /** Risultati e costo: posting letti e insiemi candidati (dimensione di set2count). */
    public record Execution(List<SearchResult> results, long postingsRead, int candidates) {}

    private final List<ColumnSet> collection;
    private final Map<String, List<Integer>> index = new HashMap<>();

    public InMemoryMergeList(List<ColumnSet> collection) {
        this.collection = List.copyOf(collection);
        for (int x = 0; x < this.collection.size(); x++) {
            for (String token : this.collection.get(x).tokens()) {
                index.computeIfAbsent(token, t -> new ArrayList<>()).add(x);
            }
        }
    }

    @Override
    public List<SearchResult> search(Query query, int k) {
        return execute(query, k).results();
    }

    public Execution execute(Query query, int k) {
        TopKOverlapSearcher.requirePositive(k);
        Map<Integer, Integer> set2count = new HashMap<>();
        long postingsRead = 0;
        for (String token : query.tokens()) {
            List<Integer> postingList = index.get(token);
            if (postingList == null) {
                continue;
            }
            for (int x : postingList) {
                set2count.merge(x, 1, Integer::sum);
                postingsRead++;
            }
        }

        List<SearchResult> results = new ArrayList<>();
        set2count.forEach((x, count) -> {
            ColumnSet column = collection.get(x);
            if (!query.excludes(column.tableId(), column.page())) {
                results.add(new SearchResult(column.columnId(), count));
            }
        });
        results.sort(SearchResult.ORDER);
        return new Execution(List.copyOf(results.subList(0, Math.min(k, results.size()))),
                postingsRead, set2count.size());
    }
}
