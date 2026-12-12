package it.uniroma3.idd.joinsearch.lucene;

import it.uniroma3.idd.joinsearch.search.MergeListExecution;
import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.SearchResult;
import it.uniroma3.idd.joinsearch.search.TopKOverlapSearcher;
import org.apache.lucene.index.LeafReader;
import org.apache.lucene.index.PostingsEnum;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.search.DocIdSetIterator;
import org.apache.lucene.util.ArrayUtil;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

/**
 * MergeList sull'indice invertito di Lucene:
 * <ol>
 *   <li>cerca ogni token di Q nel dizionario;</li>
 *   <li>se esiste, legge per intero la sua posting list e incrementa i conteggi (set2count);</li>
 *   <li>ordina i candidati per conteggio e restituisce i primi k.</li>
 * </ol>
 *
 * <p>Lucene fornisce dizionario e posting list; conteggio e selezione sono implementati qui.
 *
 * <p>set2count è un array indicizzato dal docId, più l'elenco dei docId toccati: equivale alla hash
 * map delle slide, senza hashing né allocazioni per candidato. L'array è riusato tra le query,
 * quindi un'istanza non può essere condivisa tra thread.
 */
public final class LuceneMergeListSearcher implements TopKOverlapSearcher {

    private final ColumnIndex index;
    private final int[] set2count;
    private int[] candidates = new int[1024];

    public LuceneMergeListSearcher(ColumnIndex index) {
        this.index = index;
        this.set2count = new int[index.size()];
    }

    @Override
    public List<SearchResult> search(Query query, int k) throws IOException {
        return execute(query, k).results();
    }

    public MergeListExecution execute(Query query, int k) throws IOException {
        TopKOverlapSearcher.requirePositive(k);
        LeafReader leaf = index.leaf();
        Terms terms = leaf == null ? null : leaf.terms(ColumnIndexer.VALUES);
        if (terms == null) {
            return new MergeListExecution(List.of(), 0, 0);
        }
        int candidateCount = 0;
        long postingsRead = 0;
        try {
            TermsEnum dictionary = terms.iterator();
            PostingsEnum postings = null;
            for (String token : query.tokens()) {
                if (!dictionary.seekExact(new BytesRef(token))) {
                    continue;
                }
                postings = dictionary.postings(postings, PostingsEnum.NONE);
                for (int doc = postings.nextDoc(); doc != DocIdSetIterator.NO_MORE_DOCS; doc = postings.nextDoc()) {
                    if (set2count[doc]++ == 0) {
                        candidates = ArrayUtil.grow(candidates, candidateCount + 1);
                        candidates[candidateCount++] = doc;
                    }
                    postingsRead++;
                }
            }
            discard(leaf, ColumnIndexer.TABLE, query.excludedTable());
            discard(leaf, ColumnIndexer.PAGE, query.excludedPage());
            return new MergeListExecution(topK(candidateCount, k), postingsRead, candidateCount);
        } finally {
            for (int i = 0; i < candidateCount; i++) {
                set2count[candidates[i]] = 0;
            }
        }
    }

    /** Azzera il conteggio delle colonne escluse prima di scegliere i primi k. */
    private void discard(LeafReader leaf, String field, String value) throws IOException {
        PostingsEnum docs = value == null ? null : leaf.postings(new Term(field, value), PostingsEnum.NONE);
        if (docs != null) {
            for (int d = docs.nextDoc(); d != DocIdSetIterator.NO_MORE_DOCS; d = docs.nextDoc()) {
                set2count[d] = 0;
            }
        }
    }

    /**
     * I primi k candidati con uno heap di dimensione k: O(C log k) invece di O(C log C)
     * dell'ordinamento completo, con lo stesso risultato. La chiave è (conteggio, -docId): a parità
     * di conteggio vince il docId minore, cioè il columnId minore.
     */
    private List<SearchResult> topK(int candidateCount, int k) throws IOException {
        PriorityQueue<Long> heap = new PriorityQueue<>();
        for (int i = 0; i < candidateCount; i++) {
            int doc = candidates[i];
            int count = set2count[doc];
            if (count == 0) {
                continue;
            }
            long key = (long) count << 32 | (Integer.MAX_VALUE - doc);
            if (heap.size() < k) {
                heap.add(key);
            } else if (key > heap.peek()) {
                heap.poll();
                heap.add(key);
            }
        }
        List<SearchResult> results = new ArrayList<>(heap.size());
        while (!heap.isEmpty()) {
            long key = heap.poll();
            results.add(new SearchResult(index.columnId(Integer.MAX_VALUE - (int) key), (int) (key >>> 32)));
        }
        Collections.reverse(results);
        return List.copyOf(results);
    }
}
