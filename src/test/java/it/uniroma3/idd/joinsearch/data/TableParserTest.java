package it.uniroma3.idd.joinsearch.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TableParserTest {

    private static String cell(int row, int col, boolean header, String text) {
        return """
                {"innerHTML":"<b>x</b>","isHeader":%s,"type":"TEXT","Coordinates":{"row":%d,"column":%d},\
                "cleanedText":"%s","Rows":[{"LinkBlue":true,"Title":"t","Href":"E_%s"},{"LinkBlue":false,"Href":"rosso"}]}"""
                .formatted(header, row, col, text, text);
    }

    private static Table table(String... cells) throws IOException {
        String json = """
                {"_id":{"$oid":"1"},"id":"http://dbpedia.org/resource/Italia?dbpv=2016-10&nif=table&ref=7_2",\
                "cells":[%s],"referenceContext":"Italia","maxDimensions":{"row":99,"column":99},"keyColumn":0}"""
                .formatted(String.join(",", cells));
        return ColumnExtractor.extract(new TableParser().parse(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void readsFieldsAndRecomputesDimensions() throws IOException {
        Table t = table(cell(0, 0, true, "Citta"), cell(0, 1, true, "Pop"),
                cell(1, 0, false, "Roma"), cell(1, 1, false, "3"));
        assertEquals("Italia#7_2", t.id());
        assertEquals("Italia", t.page());
        assertEquals(2, t.rows());
        assertEquals(1, t.headerRows());
        assertEquals(2, t.columns().size());
        assertEquals("Citta", t.columns().get(0).header());
        assertEquals(List.of("Roma"), t.columns().get(0).values());
        assertEquals(List.of(List.of("E_Roma")), t.columns().get(0).links());
    }

    @Test
    void keepsRowHeadersAndTotalsAsValues() throws IOException {
        Table t = table(cell(0, 0, true, "Anno"), cell(0, 1, true, "Gol"),
                cell(1, 0, true, "2005"), cell(1, 1, false, "4"),
                cell(2, 0, true, "Totale"), cell(2, 1, true, "9"));
        assertEquals(1, t.headerRows());
        assertEquals(List.of("2005", "Totale"), t.columns().get(0).values());
    }

    @Test
    void joinsMultiRowHeaders() throws IOException {
        Table t = table(cell(0, 0, true, "Lega"), cell(1, 0, true, "Gol"), cell(2, 0, false, "4"));
        assertEquals(2, t.headerRows());
        assertEquals("Lega / Gol", t.columns().get(0).header());
    }

    @Test
    void tableMadeOnlyOfHeaderCellsKeepsItsData() throws IOException {
        Table t = table(cell(0, 0, true, "A"), cell(1, 0, true, "B"), cell(2, 0, true, "C"));
        assertEquals(1, t.headerRows());
        assertEquals(List.of("B", "C"), t.columns().get(0).values());
    }

    @Test
    void tableWithoutHeaderKeepsEveryRow() throws IOException {
        Table t = table(cell(0, 0, false, "Roma"), cell(1, 0, false, "Milano"));
        assertEquals(0, t.headerRows());
        assertEquals(List.of("Roma", "Milano"), t.columns().get(0).values());
    }

    @Test
    void malformedLineIsAnError() {
        assertThrows(IOException.class, () -> new TableParser().parse("{\"id\":\"x\",\"cells\":[".getBytes()));
    }

    @Test
    void storeRoundTrip(@TempDir Path dir) throws IOException {
        Table t = table(cell(0, 0, true, "Citta"), cell(1, 0, false, "Forl\u00ec"), cell(1, 2, false, ""));
        Path file = dir.resolve("t.bin");
        try (TableStore.Writer w = new TableStore.Writer(file)) {
            w.write(t);
            w.write(t);
        }
        try (TableStore.Reader r = new TableStore.Reader(file)) {
            assertEquals(t, r.next());
            assertEquals(t, r.next());
            assertNull(r.next());
            assertNull(r.next(), "la fine del file deve restare tale");
        }
    }

    @Test
    void lineReaderHandlesLongLinesAndMissingFinalNewline(@TempDir Path dir) throws IOException {
        byte[] longLine = "x".repeat(9_000_000).getBytes();
        Path file = dir.resolve("f.txt");
        Files.write(file, ("a\n" + new String(longLine) + "\n\nfine").getBytes());
        try (JsonlReader r = new JsonlReader(file)) {
            assertArrayEquals("a".getBytes(), r.next());
            assertArrayEquals(longLine, r.next());
            assertEquals(0, r.next().length);
            assertArrayEquals("fine".getBytes(), r.next());
            assertNull(r.next());
        }
    }
}
