package it.uniroma3.idd.joinsearch.data;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Legge un file riga per riga come byte, senza decodificarlo: la decodifica avviene nei worker. */
public final class JsonlReader implements Closeable {

    private final InputStream in;
    private byte[] buffer = new byte[1 << 22];
    private int start = 0;
    private int end = 0;
    private boolean eof = false;

    public JsonlReader(Path file) throws IOException {
        this.in = Files.newInputStream(file);
    }

    /** Prossima riga senza terminatore, oppure null a fine file. */
    public byte[] next() throws IOException {
        int scan = start;
        while (true) {
            for (; scan < end; scan++) {
                if (buffer[scan] == '\n') {
                    byte[] line = Arrays.copyOfRange(buffer, start, scan);
                    start = scan + 1;
                    return line;
                }
            }
            if (eof) {
                if (start == end) {
                    return null;
                }
                byte[] line = Arrays.copyOfRange(buffer, start, end);
                start = end;
                return line;
            }
            int pending = end - start;
            byte[] target = pending > buffer.length / 2 ? new byte[buffer.length * 2] : buffer;
            System.arraycopy(buffer, start, target, 0, pending);
            buffer = target;
            start = 0;
            end = pending;
            scan = pending;
            int read = in.read(buffer, end, buffer.length - end);
            if (read < 0) {
                eof = true;
            } else {
                end += read;
            }
        }
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}
