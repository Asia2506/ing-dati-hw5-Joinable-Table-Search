package it.uniroma3.idd.joinsearch.data;

import java.util.List;

/**
 * Tabella in forma colonnare, dopo la separazione tra intestazione e dati.
 *
 * @param rows       righe totali, intestazione inclusa
 * @param headerRows righe iniziali riconosciute come intestazione
 */
public record Table(String id, String page, int keyColumn, int rows, int headerRows, List<Column> columns) {

    /** Colonna con i testi originali delle celle dati presenti (anche vuoti) e i link di ciascuna. */
    public record Column(int index, String header, List<String> values, List<List<String>> links) {}

    public int dataRows() {
        return rows - headerRows;
    }

    public String columnId(Column column) {
        return id + "#" + column.index();
    }
}
