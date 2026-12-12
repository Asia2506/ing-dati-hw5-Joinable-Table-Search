package it.uniroma3.idd.joinsearch.data;

import java.util.List;

/** Tabella come appare nel JSON: un elenco di celle con coordinate (indici da 0). */
public record RawTable(String id, String page, int keyColumn,
                       int declaredMaxRow, int declaredMaxColumn, List<Cell> cells) {

    /** {@code links} contiene i titoli delle pagine Wikipedia linkate dalla cella. */
    public record Cell(int row, int column, boolean header, String type, String text, List<String> links) {}
}
