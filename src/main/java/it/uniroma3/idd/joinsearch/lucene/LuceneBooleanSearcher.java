package it.uniroma3.idd.joinsearch.lucene;

import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.SearchResult;
import it.uniroma3.idd.joinsearch.search.TopKOverlapSearcher;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopScoreDocCollectorManager;
import org.apache.lucene.search.similarities.BooleanSimilarity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Termine di confronto: la stessa ricerca espressa con il motore standard di Lucene. È una OR dei
 * token di Q in cui ogni termine vale 1, quindi il punteggio è |Q ∩ X|. A differenza di MergeList,
 * Lucene può saltare i documenti che non possono entrare nei primi k (dynamic pruning).
 */
public final class LuceneBooleanSearcher implements TopKOverlapSearcher {

    private final ColumnIndex index;
    private final IndexSearcher searcher;

    public LuceneBooleanSearcher(ColumnIndex index) {
        this.index = index;
        this.searcher = new IndexSearcher(index.reader());
        searcher.setSimilarity(new BooleanSimilarity());
        searcher.setQueryCache(null);
        // Il limite predefinito (1024 clausole) è inferiore alla colonna più grande del dataset.
        IndexSearcher.setMaxClauseCount(Integer.MAX_VALUE);
    }

    @Override
    public List<SearchResult> search(Query query, int k) throws IOException {
        TopKOverlapSearcher.requirePositive(k);
        if (query.tokens().isEmpty() || index.size() == 0) {
            return List.of();
        }
        BooleanQuery.Builder bq = new BooleanQuery.Builder();
        for (String token : query.tokens()) {
            bq.add(new TermQuery(new Term(ColumnIndexer.VALUES, token)), BooleanClause.Occur.SHOULD);
        }
        if (query.excludedTable() != null) {
            bq.add(new TermQuery(new Term(ColumnIndexer.TABLE, query.excludedTable())), BooleanClause.Occur.MUST_NOT);
        }
        if (query.excludedPage() != null) {
            bq.add(new TermQuery(new Term(ColumnIndexer.PAGE, query.excludedPage())), BooleanClause.Occur.MUST_NOT);
        }
        int hits = Math.min(k, index.size());
        List<SearchResult> results = new ArrayList<>(hits);
        for (ScoreDoc hit : searcher.search(bq.build(), new TopScoreDocCollectorManager(hits, hits)).scoreDocs) {
            results.add(new SearchResult(index.columnId(hit.doc), Math.round(hit.score)));
        }
        return List.copyOf(results);
    }
}
