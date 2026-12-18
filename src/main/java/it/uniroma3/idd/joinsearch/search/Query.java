package it.uniroma3.idd.joinsearch.search;

import it.uniroma3.idd.joinsearch.data.Tokenization;
import it.uniroma3.idd.joinsearch.lucene.CellAnalyzers;

import java.util.List;
import java.util.Set;

/**
 * Insieme Q da cercare.
 *
 * @param tokens        valori già normalizzati
 * @param excludedTable tabella da escludere dai risultati, oppure null
 * @param excludedPage  pagina da escludere dai risultati, oppure null
 */
public record Query(Set<String> tokens, String excludedTable, String excludedPage) {

    /** Query da valori liberi, normalizzati come quelli indicizzati. */
    public static Query ofValues(List<String> values) {
        return new Query(CellAnalyzers.tokens(Tokenization.SYSTEM.analyzer(), values), null, null);
    }

    /** Query da una colonna della collezione: la sua stessa tabella non è un risultato utile. */
    public static Query ofColumn(ColumnSet column) {
        return new Query(column.tokens(), column.tableId(), null);
    }

    /** Come {@link #ofColumn}, ma esclude l'intera pagina Wikipedia, che spesso ha tabelle gemelle. */
    public static Query ofColumnOutsidePage(ColumnSet column) {
        return new Query(column.tokens(), column.tableId(), column.page());
    }

    public boolean excludes(String tableId, String page) {
        return tableId.equals(excludedTable) || (excludedPage != null && excludedPage.equals(page));
    }
}
