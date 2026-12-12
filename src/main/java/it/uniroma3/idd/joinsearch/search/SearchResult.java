package it.uniroma3.idd.joinsearch.search;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;

/** Una colonna trovata e il suo overlap |Q ∩ X|. */
public record SearchResult(String columnId, int overlap) {

    /**
     * Overlap decrescente; a parità, ordine dei byte UTF-8 di columnId. La definizione formale
     * ammette qualsiasi scelta tra i pari merito: un criterio fisso rende il risultato unico e
     * confrontabile tra implementazioni. È lo stesso ordine usato da Lucene per le stringhe.
     */
    public static final Comparator<SearchResult> ORDER = Comparator.comparingInt(SearchResult::overlap).reversed()
            .thenComparing(r -> r.columnId().getBytes(StandardCharsets.UTF_8), Arrays::compareUnsigned);
}
