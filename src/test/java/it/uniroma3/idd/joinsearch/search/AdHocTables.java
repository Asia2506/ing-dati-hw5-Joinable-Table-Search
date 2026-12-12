package it.uniroma3.idd.joinsearch.search;

import it.uniroma3.idd.joinsearch.data.ColumnExtractor;
import it.uniroma3.idd.joinsearch.data.RawTable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Carica adhoc-tables.txt passando per la stessa catena usata sul dataset reale. */
final class AdHocTables {

    private AdHocTables() {}

    static List<ColumnSet> load() throws IOException {
        String text;
        try (InputStream in = AdHocTables.class.getResourceAsStream("/adhoc-tables.txt")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<ColumnSet> sets = new ArrayList<>();
        String name = null;
        int row = 0;
        List<RawTable.Cell> cells = new ArrayList<>();
        for (String line : (text + "\n== ").lines().toList()) {
            if (line.startsWith("==")) {
                if (name != null) {
                    sets.addAll(ColumnSet.of(ColumnExtractor.extract(
                            new RawTable(name, name, 0, -1, -1, List.copyOf(cells)))));
                }
                name = line.substring(2).strip();
                row = 0;
                cells.clear();
            } else if (!line.isBlank() && !line.startsWith("#")) {
                String[] values = line.split("\\|", -1);
                for (int c = 0; c < values.length; c++) {
                    cells.add(new RawTable.Cell(row, c, row == 0, "TEXT", values[c], List.of()));
                }
                row++;
            }
        }
        return sets;
    }

    static ColumnSet column(List<ColumnSet> sets, String columnId) {
        return sets.stream().filter(s -> s.columnId().equals(columnId)).findFirst().orElseThrow();
    }
}
