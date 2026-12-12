package it.uniroma3.idd.joinsearch.data;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Parser streaming di una riga di tables.json. Legge solo i campi utili e salta gli altri
 * (in particolare innerHTML, che costituisce gran parte del file). Thread-safe.
 */
public final class TableParser {

    private static final String ID_PREFIX = "http://dbpedia.org/resource/";
    private static final String REF_MARK = "&ref=";

    private final JsonFactory factory = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxStringLength(Integer.MAX_VALUE).build())
            .build();

    public RawTable parse(byte[] json) throws IOException {
        String id = null;
        String page = null;
        int keyColumn = -1;
        int[] max = {-1, -1};
        List<RawTable.Cell> cells = new ArrayList<>();
        try (JsonParser p = factory.createParser(json)) {
            if (p.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("La riga non contiene un oggetto JSON");
            }
            while (p.nextToken() != JsonToken.END_OBJECT) {
                String field = p.currentName();
                p.nextToken();
                switch (field) {
                    case "id" -> id = p.getValueAsString();
                    case "referenceContext" -> page = p.getValueAsString();
                    case "keyColumn" -> keyColumn = p.getValueAsInt(-1);
                    case "maxDimensions" -> max = coordinates(p);
                    case "cells" -> {
                        while (p.nextToken() != JsonToken.END_ARRAY) {
                            cells.add(cell(p));
                        }
                    }
                    default -> p.skipChildren();
                }
            }
        }
        if (id == null) {
            throw new IOException("Tabella senza campo id");
        }
        return new RawTable(shortId(id), page, keyColumn, max[0], max[1], cells);
    }

    private static RawTable.Cell cell(JsonParser p) throws IOException {
        int[] at = {-1, -1};
        boolean header = false;
        String type = "";
        String text = "";
        List<String> links = List.of();
        while (p.nextToken() != JsonToken.END_OBJECT) {
            String field = p.currentName();
            p.nextToken();
            switch (field) {
                case "Coordinates" -> at = coordinates(p);
                case "isHeader" -> header = p.getValueAsBoolean();
                case "type" -> type = p.getValueAsString("");
                case "cleanedText" -> text = p.getValueAsString("");
                case "Rows" -> links = links(p);
                default -> p.skipChildren();
            }
        }
        if (at[0] < 0 || at[1] < 0) {
            throw new IOException("Cella senza coordinate valide");
        }
        return new RawTable.Cell(at[0], at[1], header, type, text, links);
    }

    private static int[] coordinates(JsonParser p) throws IOException {
        int[] at = {-1, -1};
        while (p.nextToken() != JsonToken.END_OBJECT) {
            String field = p.currentName();
            p.nextToken();
            if (field.equals("row")) {
                at[0] = p.getValueAsInt(-1);
            } else if (field.equals("column")) {
                at[1] = p.getValueAsInt(-1);
            } else {
                p.skipChildren();
            }
        }
        return at;
    }

    /** Solo i link "blu", cioè verso pagine Wikipedia esistenti: identificano un'entità. */
    private static List<String> links(JsonParser p) throws IOException {
        if (p.currentToken() != JsonToken.START_ARRAY) {
            p.skipChildren();
            return List.of();
        }
        List<String> links = new ArrayList<>(1);
        while (p.nextToken() != JsonToken.END_ARRAY) {
            boolean blue = false;
            String href = null;
            while (p.nextToken() != JsonToken.END_OBJECT) {
                String field = p.currentName();
                p.nextToken();
                switch (field) {
                    case "LinkBlue" -> blue = p.getValueAsBoolean();
                    case "Href" -> href = p.getValueAsString();
                    default -> p.skipChildren();
                }
            }
            if (blue && href != null && !href.isEmpty()) {
                links.add(href);
            }
        }
        return links;
    }

    /** "http://dbpedia.org/resource/Pagina?dbpv=...&ref=7_2" diventa "Pagina#7_2". */
    static String shortId(String id) {
        int ref = id.lastIndexOf(REF_MARK);
        int query = id.lastIndexOf("?dbpv=");
        if (!id.startsWith(ID_PREFIX) || ref < 0 || query < 0) {
            return id;
        }
        return id.substring(ID_PREFIX.length(), query) + "#" + id.substring(ref + REF_MARK.length());
    }
}
