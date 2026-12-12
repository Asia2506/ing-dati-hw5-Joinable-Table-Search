package it.uniroma3.idd.joinsearch.data;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Formato binario compatto delle tabelle in forma colonnare. Conserva i testi originali, così
 * le fasi successive possono cambiare normalizzazione senza rileggere il JSON da 15 GB.
 */
public final class TableStore {

    private static final int MAGIC = 0x4A545331; // "JTS1"

    private TableStore() {}

    public static final class Writer implements Closeable {
        private final DataOutputStream out;

        public Writer(Path file) throws IOException {
            out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file), 1 << 20));
            out.writeInt(MAGIC);
        }

        public void write(Table t) throws IOException {
            out.writeByte(1);
            string(t.id());
            string(t.page() == null ? "" : t.page());
            out.writeInt(t.keyColumn());
            out.writeInt(t.rows());
            out.writeInt(t.headerRows());
            out.writeInt(t.columns().size());
            for (Table.Column c : t.columns()) {
                string(c.header());
                out.writeInt(c.values().size());
                for (int i = 0; i < c.values().size(); i++) {
                    string(c.values().get(i));
                    List<String> links = c.links().get(i);
                    out.writeShort(links.size());
                    for (String link : links) {
                        string(link);
                    }
                }
            }
        }

        private void string(String s) throws IOException {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            out.writeInt(b.length);
            out.write(b);
        }

        /** Il marcatore finale permette al lettore di riconoscere un file troncato. */
        @Override
        public void close() throws IOException {
            out.writeByte(0);
            out.close();
        }
    }

    public static final class Reader implements Closeable {
        private final DataInputStream in;
        private boolean finished = false;

        public Reader(Path file) throws IOException {
            in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 20));
            if (in.readInt() != MAGIC) {
                in.close();
                throw new IOException("Formato non riconosciuto: " + file);
            }
        }

        /** Prossima tabella, oppure null a fine file (anche se richiamato di nuovo). */
        public Table next() throws IOException {
            if (finished || in.readByte() == 0) {
                finished = true;
                return null;
            }
            String id = string();
            String page = string();
            int key = in.readInt();
            int rows = in.readInt();
            int headerRows = in.readInt();
            int cols = in.readInt();
            List<Table.Column> columns = new ArrayList<>(cols);
            for (int i = 0; i < cols; i++) {
                String header = string();
                int n = in.readInt();
                List<String> values = new ArrayList<>(n);
                List<List<String>> links = new ArrayList<>(n);
                for (int j = 0; j < n; j++) {
                    values.add(string());
                    int m = in.readUnsignedShort();
                    List<String> l = m == 0 ? List.of() : new ArrayList<>(m);
                    for (int k = 0; k < m; k++) {
                        l.add(string());
                    }
                    links.add(l);
                }
                columns.add(new Table.Column(i, header, values, links));
            }
            return new Table(id, page, key, rows, headerRows, columns);
        }

        private String string() throws IOException {
            byte[] b = new byte[in.readInt()];
            in.readFully(b);
            return new String(b, StandardCharsets.UTF_8);
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
