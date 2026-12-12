package it.uniroma3.idd.joinsearch.lucene;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.search.ColumnSet;
import it.uniroma3.idd.joinsearch.search.InMemoryMergeList;
import it.uniroma3.idd.joinsearch.search.MergeListExecution;
import it.uniroma3.idd.joinsearch.search.Query;
import it.uniroma3.idd.joinsearch.search.TopKOverlapSearcher;
import it.uniroma3.idd.joinsearch.search.TopKOverlapSearcherContract;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Le due ricerche su Lucene devono superare lo stesso contratto dell'algoritmo di riferimento. */
class LuceneSearchersTest {

    private static Table table(String id, String page, List<List<String>> columns) {
        List<Table.Column> out = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            List<String> values = columns.get(i);
            out.add(new Table.Column(i, "h" + i, values, values.stream().map(v -> List.<String>of()).toList()));
        }
        return new Table(id, page, 0, 1, 0, out);
    }

    static ColumnIndex index(List<ColumnSet> collection) throws IOException {
        Directory directory = new ByteBuffersDirectory();
        ColumnIndexer.buildSets(collection, directory);
        return new ColumnIndex(directory);
    }

    @Nested
    class MergeList extends TopKOverlapSearcherContract {

        @Override
        protected TopKOverlapSearcher build(List<ColumnSet> collection) throws IOException {
            return new LuceneMergeListSearcher(index(collection));
        }

        @Override
        protected int randomCollections() {
            return 500;
        }

        @Test
        void sameCostAsTheReferenceImplementation() throws IOException {
            List<ColumnSet> sets = slideCollection();
            MergeListExecution lucene = new LuceneMergeListSearcher(index(sets)).execute(SLIDE_QUERY, 3);
            assertEquals(new InMemoryMergeList(sets).execute(SLIDE_QUERY, 3), lucene);
            assertEquals(24, lucene.postingsRead());
        }
    }

    @Nested
    class BooleanOr extends TopKOverlapSearcherContract {

        @Override
        protected TopKOverlapSearcher build(List<ColumnSet> collection) throws IOException {
            return new LuceneBooleanSearcher(index(collection));
        }

        @Override
        protected int randomCollections() {
            return 500;
        }
    }

    @Test
    void parallelIndexingFromStore(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("t.bin");
        int tables = 5000;
        try (TableStore.Writer w = new TableStore.Writer(file)) {
            for (int i = 0; i < tables; i++) {
                w.write(table("T" + i, "P" + i / 2, List.of(List.of("Comune", "v" + i), List.of("\u2014", ""))));
            }
        }
        Directory directory = new ByteBuffersDirectory();
        try (TableStore.Reader r = new TableStore.Reader(file)) {
            ColumnIndexer.build(r, directory);
        }
        try (ColumnIndex index = new ColumnIndex(directory)) {
            assertEquals(tables, index.size());
            MergeListExecution e = new LuceneMergeListSearcher(index)
                    .execute(Query.ofValues(List.of("comune", "V4321")), 2);
            assertEquals(tables + 1, e.postingsRead());
            assertEquals("T4321#0", e.results().get(0).columnId());
            assertEquals("T0#0", e.results().get(1).columnId());
            assertEquals(List.of("comune", "v7"), List.copyOf(index.find("T7#0").set().tokens()));
            assertEquals("h0", index.find("T7#0").header());
            assertNull(index.find("T7#1"));
            assertEquals(2, index.columnsOfPage("P3").size());
            assertEquals(0, index.columnsOfPage("assente").size());
        }
    }

    @Test
    void duplicateColumnIdsAreRejected() {
        ColumnSet a = new ColumnSet("a", "t", "p", Set.of("x"));
        assertThrows(IOException.class, () -> index(List.of(a, a)));
    }
}
