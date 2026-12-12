package it.uniroma3.idd.joinsearch.search;

import java.io.IOException;
import java.util.List;

/**
 * Top-k overlap set similarity search: al più k insiemi X con |Q ∩ X| &gt; 0, tali che nessun
 * insieme escluso abbia un overlap maggiore di quello del k-esimo.
 */
public interface TopKOverlapSearcher {

    /**
     * @return i risultati secondo {@link SearchResult#ORDER}
     * @throws IllegalArgumentException se k non è positivo
     */
    List<SearchResult> search(Query query, int k) throws IOException;

    static void requirePositive(int k) {
        if (k <= 0) {
            throw new IllegalArgumentException("k deve essere positivo: " + k);
        }
    }
}
