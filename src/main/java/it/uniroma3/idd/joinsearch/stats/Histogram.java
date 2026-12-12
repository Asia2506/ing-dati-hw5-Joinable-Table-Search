package it.uniroma3.idd.joinsearch.stats;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Distribuzione esatta di una grandezza intera: media e percentili non sono approssimati. */
final class Histogram {

    private final TreeMap<Integer, Long> counts = new TreeMap<>();
    private long total = 0;
    private long sum = 0;

    void add(int value) {
        counts.merge(value, 1L, Long::sum);
        total++;
        sum += value;
    }

    long total() {
        return total;
    }

    long sum() {
        return sum;
    }

    double mean() {
        return total == 0 ? 0 : (double) sum / total;
    }

    int max() {
        return counts.isEmpty() ? 0 : counts.lastKey();
    }

    /** Quante osservazioni hanno valore almeno pari a {@code value}. */
    long atLeast(int value) {
        return counts.tailMap(value, true).values().stream().mapToLong(Long::longValue).sum();
    }

    /** Percentile nearest-rank, con q in (0, 1]. */
    int percentile(double q) {
        long rank = (long) Math.ceil(q * total);
        long seen = 0;
        for (Map.Entry<Integer, Long> e : counts.entrySet()) {
            seen += e.getValue();
            if (seen >= rank) {
                return e.getKey();
            }
        }
        return 0;
    }

    void writeCsv(Path file, String valueName, String countName) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(valueName + "," + countName);
        counts.forEach((v, c) -> lines.add(v + "," + c));
        Files.write(file, lines);
    }
}
