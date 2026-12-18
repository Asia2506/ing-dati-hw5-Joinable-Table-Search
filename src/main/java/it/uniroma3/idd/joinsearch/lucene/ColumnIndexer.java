package it.uniroma3.idd.joinsearch.lucene;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.data.Tokenization;
import it.uniroma3.idd.joinsearch.search.ColumnSet;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.Sort;
import org.apache.lucene.search.SortField;
import org.apache.lucene.store.Directory;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;

/**
 * Costruisce l'indice invertito token → colonne. Ogni colonna non vuota è un documento; ogni valore
 * distinto è un termine non analizzato del campo {@link #VALUES}.
 *
 * <p>L'indice finale ha un solo segmento, ordinato per columnId. Così il docId segue l'ordine usato
 * per i pareggi e la ricerca non deve leggere altri dati per decidere tra colonne a pari overlap.
 */
public final class ColumnIndexer {

    /** Solo posting di docId: un insieme non ha frequenze né posizioni. */
    static final String VALUES = "values";
    static final String COLUMN_ID = "columnId";
    static final String TABLE = "table";
    static final String PAGE = "page";
    static final String HEADER = "header";
    /** Copia dei valori, usata per mostrare i risultati e per cercare a partire da una colonna. */
    static final String CONTENT = "content";

    private static final int BATCH_TABLES = 2000;

    private ColumnIndexer() {}

    /** Indicizza tutte le tabelle del file compatto, in parallelo. Sostituisce un indice esistente. */
    public static void build(TableStore.Reader tables, Directory directory) throws IOException {
        build(tables, directory, Tokenization.SYSTEM, t -> true);
    }

    /** Variante per gli esperimenti: altra definizione dei token, o solo una parte delle tabelle. */
    public static void build(TableStore.Reader tables, Directory directory, Tokenization tokenization,
                             Predicate<Table> filter) throws IOException {
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        try (IndexWriter writer = new IndexWriter(directory, config().setRAMBufferSizeMB(1024));
             ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            Deque<Future<?>> pending = new ArrayDeque<>();
            List<Table> batch = new ArrayList<>();
            Table table;
            do {
                table = tables.next();
                if (table != null && filter.test(table)) {
                    batch.add(table);
                }
                if (batch.size() == BATCH_TABLES || (table == null && !batch.isEmpty())) {
                    List<Table> work = batch;
                    batch = new ArrayList<>();
                    pending.add(pool.submit(() -> {
                        for (Table t : work) {
                            add(writer, t, tokenization);
                        }
                        return null;
                    }));
                }
                while (!pending.isEmpty() && (table == null || pending.size() > 2 * threads)) {
                    await(pending.remove());
                }
            } while (table != null);
            writer.forceMerge(1);
        }
    }

    /** Indicizza insiemi già pronti, per collezioni piccole. */
    public static void buildSets(Iterable<ColumnSet> sets, Directory directory) throws IOException {
        try (IndexWriter writer = new IndexWriter(directory, config())) {
            for (ColumnSet set : sets) {
                writer.addDocument(document(set, ""));
            }
            writer.forceMerge(1);
        }
    }

    private static IndexWriterConfig config() {
        return new IndexWriterConfig()
                .setOpenMode(IndexWriterConfig.OpenMode.CREATE)
                .setIndexSort(new Sort(new SortField(COLUMN_ID, SortField.Type.STRING)));
    }

    private static void add(IndexWriter writer, Table table, Tokenization tokenization) throws IOException {
        for (Table.Column column : table.columns()) {
            Set<String> tokens = tokenization.tokens(table, column);
            if (!tokens.isEmpty()) {
                writer.addDocument(document(
                        new ColumnSet(table.columnId(column), table.id(), table.page(), tokens), column.header()));
            }
        }
    }

    private static Document document(ColumnSet set, String header) {
        Document doc = new Document();
        for (String token : set.tokens()) {
            doc.add(new StringField(VALUES, token, Field.Store.NO));
        }
        doc.add(new SortedDocValuesField(COLUMN_ID, new BytesRef(set.columnId())));
        doc.add(new StringField(TABLE, set.tableId(), Field.Store.YES));
        doc.add(new StringField(PAGE, set.page(), Field.Store.YES));
        doc.add(new StoredField(HEADER, header));
        // I token normalizzati non contengono mai un a capo, che quindi può separarli.
        doc.add(new StoredField(CONTENT, String.join("\n", set.tokens())));
        return doc;
    }

    private static void await(Future<?> future) throws IOException {
        try {
            future.get();
        } catch (ExecutionException e) {
            throw new IOException("Indicizzazione fallita", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Indicizzazione interrotta", e);
        }
    }
}
