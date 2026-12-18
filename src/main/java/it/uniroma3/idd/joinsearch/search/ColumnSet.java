package it.uniroma3.idd.joinsearch.search;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.Tokenization;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Un insieme X della collezione Ω: i valori distinti, normalizzati e non nulli di una colonna. */
public record ColumnSet(String columnId, String tableId, String page, Set<String> tokens) {

    /** Gli insiemi di una tabella. Le colonne senza valori sono omesse: non possono avere overlap. */
    public static List<ColumnSet> of(Table table) {
        List<ColumnSet> sets = new ArrayList<>(table.columns().size());
        for (Table.Column column : table.columns()) {
            Set<String> tokens = Tokenization.SYSTEM.tokens(table, column);
            if (!tokens.isEmpty()) {
                sets.add(new ColumnSet(table.columnId(column), table.id(), table.page(), tokens));
            }
        }
        return sets;
    }
}
