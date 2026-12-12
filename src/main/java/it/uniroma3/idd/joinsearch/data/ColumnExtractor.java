package it.uniroma3.idd.joinsearch.data;

import java.util.ArrayList;
import java.util.List;

/**
 * Trasforma l'elenco di celle in colonne, separando intestazione e dati.
 *
 * <p>Regola: sono intestazione le righe iniziali composte solo da celle header. Le celle header
 * successive (chiavi di riga marcate &lt;th&gt;, totali) restano valori. Se tutta la tabella è
 * marcata header, solo la prima riga è considerata intestazione.
 *
 * <p>Le dimensioni sono ricalcolate dalle coordinate, perché maxDimensions contiene anomalie.
 */
public final class ColumnExtractor {

    private ColumnExtractor() {}

    public static Table extract(RawTable raw) {
        int rows = 0;
        int cols = 0;
        for (RawTable.Cell c : raw.cells()) {
            rows = Math.max(rows, c.row() + 1);
            cols = Math.max(cols, c.column() + 1);
        }
        int headerRows = headerRows(raw, rows);

        List<StringBuilder> headers = new ArrayList<>(cols);
        List<Table.Column> columns = new ArrayList<>(cols);
        List<List<String>> values = new ArrayList<>(cols);
        List<List<List<String>>> links = new ArrayList<>(cols);
        for (int i = 0; i < cols; i++) {
            headers.add(new StringBuilder());
            values.add(new ArrayList<>());
            links.add(new ArrayList<>());
        }
        for (RawTable.Cell c : raw.cells()) {
            if (c.row() >= headerRows) {
                values.get(c.column()).add(c.text());
                links.get(c.column()).add(c.links());
            } else if (!c.text().isBlank()) {
                StringBuilder h = headers.get(c.column());
                h.append(h.isEmpty() ? "" : " / ").append(c.text().strip());
            }
        }
        for (int i = 0; i < cols; i++) {
            columns.add(new Table.Column(i, headers.get(i).toString(), values.get(i), links.get(i)));
        }
        return new Table(raw.id(), raw.page(), raw.keyColumn(), rows, headerRows, columns);
    }

    private static int headerRows(RawTable raw, int rows) {
        boolean[] hasData = new boolean[rows];
        boolean[] present = new boolean[rows];
        for (RawTable.Cell c : raw.cells()) {
            present[c.row()] = true;
            hasData[c.row()] |= !c.header();
        }
        int n = 0;
        while (n < rows && present[n] && !hasData[n]) {
            n++;
        }
        return n == rows ? Math.min(1, rows) : n;
    }
}
