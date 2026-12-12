package it.uniroma3.idd.joinsearch.stats;

import it.uniroma3.idd.joinsearch.data.ColumnExtractor;
import it.uniroma3.idd.joinsearch.data.RawTable;
import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.ValueNormalizer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Misure calcolate su una singola tabella, in parallelo e senza stato condiviso. */
record TableProfile(Table table, List<ColumnProfile> columns, Map<String, Integer> cellTypes,
                    int dataCells, int emptyCells, int placeholderCells, int missingCells,
                    int duplicateCoordinates, boolean dimensionMismatch) {

    /** @param nonNullCells celle dati con un valore; {@code linkedCells} quelle che hanno anche un link */
    record ColumnProfile(int index, Set<String> set, int nonNullCells, int linkedCells, boolean numeric) {}

    private static final Pattern NUMERIC = Pattern.compile("[\\d\\s.,:/()+%$€£\\p{Pd}\\u2212]*\\d[\\d\\s.,:/()+%$€£\\p{Pd}\\u2212]*");

    static TableProfile of(RawTable raw) {
        Table table = ColumnExtractor.extract(raw);
        Map<String, Integer> types = new HashMap<>();
        Set<Long> coordinates = new HashSet<>(raw.cells().size() * 2);
        for (RawTable.Cell c : raw.cells()) {
            types.merge(c.header() ? "HEADER" : c.type(), 1, Integer::sum);
            coordinates.add((long) c.row() << 32 | c.column());
        }
        List<ColumnProfile> columns = new ArrayList<>(table.columns().size());
        int data = 0;
        int empty = 0;
        int placeholder = 0;
        for (Table.Column column : table.columns()) {
            Set<String> set = new LinkedHashSet<>();
            int nonNull = 0;
            int linked = 0;
            for (int i = 0; i < column.values().size(); i++) {
                String v = ValueNormalizer.normalize(column.values().get(i));
                data++;
                if (v.isEmpty()) {
                    empty++;
                } else if (ValueNormalizer.isPlaceholder(v)) {
                    placeholder++;
                } else {
                    nonNull++;
                    set.add(v);
                    if (!column.links().get(i).isEmpty()) {
                        linked++;
                    }
                }
            }
            boolean numeric = !set.isEmpty() && set.stream().allMatch(v -> NUMERIC.matcher(v).matches());
            columns.add(new ColumnProfile(column.index(), set, nonNull, linked, numeric));
        }
        int cols = table.columns().size();
        long grid = (long) table.rows() * cols;
        boolean mismatch = raw.declaredMaxRow() + 1 != table.rows() || raw.declaredMaxColumn() + 1 != cols;
        return new TableProfile(table, columns, types, data, empty, placeholder,
                Math.toIntExact(grid - coordinates.size()), raw.cells().size() - coordinates.size(), mismatch);
    }
}
