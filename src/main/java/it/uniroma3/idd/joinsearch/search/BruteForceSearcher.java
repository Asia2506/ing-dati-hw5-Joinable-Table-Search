package it.uniroma3.idd.joinsearch.search;

import java.util.ArrayList;
import java.util.List;

/**
 * Oracolo esatto: calcola |Q ∩ X| per ogni X della collezione, senza indice. Non condivide con
 * MergeList il modo di contare, quindi può rivelarne gli errori.
 */
public final class BruteForceSearcher implements TopKOverlapSearcher {

    private final List<ColumnSet> collection;

    public BruteForceSearcher(List<ColumnSet> collection) {
        this.collection = List.copyOf(collection);
    }

    @Override
    public List<SearchResult> search(Query query, int k) {
        TopKOverlapSearcher.requirePositive(k);
        List<SearchResult> results = new ArrayList<>();
        for (ColumnSet x : collection) {
            if (query.excludes(x.tableId(), x.page())) {
                continue;
            }
            int overlap = 0;
            for (String token : query.tokens()) {
                if (x.tokens().contains(token)) {
                    overlap++;
                }
            }
            if (overlap > 0) {
                results.add(new SearchResult(x.columnId(), overlap));
            }
        }
        results.sort(SearchResult.ORDER);
        return List.copyOf(results.subList(0, Math.min(k, results.size())));
    }
}
