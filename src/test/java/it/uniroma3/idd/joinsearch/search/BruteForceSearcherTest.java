package it.uniroma3.idd.joinsearch.search;

import java.util.List;

/** Anche l'oracolo deve rispettare il contratto: gli esempi attesi sono calcolati a mano. */
class BruteForceSearcherTest extends TopKOverlapSearcherContract {

    @Override
    protected TopKOverlapSearcher build(List<ColumnSet> collection) {
        return new BruteForceSearcher(collection);
    }
}
