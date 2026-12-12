package it.uniroma3.idd.joinsearch.lucene;

import it.uniroma3.idd.joinsearch.search.ColumnSet;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.LeafReader;
import org.apache.lucene.index.PostingsEnum;
import org.apache.lucene.index.SortedDocValues;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.DocIdSetIterator;
import org.apache.lucene.store.Directory;
import org.apache.lucene.util.BytesRef;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Accesso in lettura all'indice creato da {@link ColumnIndexer}.
 *
 * <p>I documenti sono ordinati per columnId e gli id sono unici: la posizione di un id nel dizionario
 * ordinato coincide quindi con il docId, e la conversione non richiede strutture aggiuntive.
 */
public final class ColumnIndex implements Closeable {

    /** Colonna con i dati necessari a mostrarla. */
    public record StoredColumn(ColumnSet set, String header) {}

    private final DirectoryReader reader;

    public ColumnIndex(Directory directory) throws IOException {
        reader = DirectoryReader.open(directory);
        boolean valid = reader.leaves().size() <= 1 && !reader.hasDeletions();
        if (valid && size() > 0) {
            valid = columnIds().getValueCount() == size();
        }
        if (!valid) {
            reader.close();
            throw new IOException("Indice non valido: servono un solo segmento e columnId unici");
        }
    }

    public int size() {
        return reader.maxDoc();
    }

    DirectoryReader reader() {
        return reader;
    }

    /** L'unico segmento, oppure null se l'indice è vuoto. */
    LeafReader leaf() {
        return reader.leaves().isEmpty() ? null : reader.leaves().get(0).reader();
    }

    private SortedDocValues columnIds() throws IOException {
        return leaf().getSortedDocValues(ColumnIndexer.COLUMN_ID);
    }

    String columnId(int doc) throws IOException {
        return columnIds().lookupOrd(doc).utf8ToString();
    }

    /** La colonna con l'id indicato, oppure null se non esiste. */
    public StoredColumn find(String columnId) throws IOException {
        if (size() == 0) {
            return null;
        }
        int doc = columnIds().lookupTerm(new BytesRef(columnId));
        return doc < 0 ? null : load(doc);
    }

    /** Le colonne di una pagina Wikipedia, in ordine di id. */
    public List<StoredColumn> columnsOfPage(String page) throws IOException {
        List<StoredColumn> columns = new ArrayList<>();
        PostingsEnum docs = size() == 0 ? null
                : leaf().postings(new Term(ColumnIndexer.PAGE, page), PostingsEnum.NONE);
        if (docs != null) {
            for (int d = docs.nextDoc(); d != DocIdSetIterator.NO_MORE_DOCS; d = docs.nextDoc()) {
                columns.add(load(d));
            }
        }
        return columns;
    }

    private StoredColumn load(int doc) throws IOException {
        Document d = leaf().storedFields().document(doc);
        Set<String> tokens = new LinkedHashSet<>(List.of(d.get(ColumnIndexer.CONTENT).split("\n")));
        return new StoredColumn(new ColumnSet(columnId(doc), d.get(ColumnIndexer.TABLE),
                d.get(ColumnIndexer.PAGE), tokens), d.get(ColumnIndexer.HEADER));
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
