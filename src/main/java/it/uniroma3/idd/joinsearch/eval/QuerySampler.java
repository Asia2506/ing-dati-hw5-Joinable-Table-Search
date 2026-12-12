package it.uniroma3.idd.joinsearch.eval;

import it.uniroma3.idd.joinsearch.data.Table;
import it.uniroma3.idd.joinsearch.data.TableStore;
import it.uniroma3.idd.joinsearch.search.ColumnSet;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Campione di colonne-query stratificato per cardinalità: lo stesso numero per ogni fascia di |Q|.
 * Un campione uniforme conterrebbe quasi solo colonne piccole (la mediana è 6 valori).
 */
public final class QuerySampler {

    /** Fascia di cardinalità, estremi inclusi. */
    public record Stratum(int min, int max) {
        boolean contains(int size) {
            return size >= min && size <= max;
        }

        @Override
        public String toString() {
            return max == Integer.MAX_VALUE ? ">" + (min - 1) : min + "-" + max;
        }
    }

    public record Sampled(Stratum stratum, ColumnSet column) {}

    /** Le colonne con un solo valore sono escluse: l'unico overlap possibile è 1. */
    public static final List<Stratum> STRATA = List.of(new Stratum(2, 5), new Stratum(6, 10),
            new Stratum(11, 50), new Stratum(51, 200), new Stratum(201, Integer.MAX_VALUE));

    private QuerySampler() {}

    /** Reservoir sampling: una sola lettura, ogni colonna di una fascia ha la stessa probabilità. */
    public static List<Sampled> sample(Path store, int perStratum, long seed) throws IOException {
        Random random = new Random(seed);
        List<List<ColumnSet>> reservoirs = new ArrayList<>();
        STRATA.forEach(s -> reservoirs.add(new ArrayList<>()));
        long[] seen = new long[STRATA.size()];
        try (TableStore.Reader reader = new TableStore.Reader(store)) {
            for (Table t = reader.next(); t != null; t = reader.next()) {
                for (ColumnSet column : ColumnSet.of(t)) {
                    for (int s = 0; s < STRATA.size(); s++) {
                        if (STRATA.get(s).contains(column.tokens().size())) {
                            List<ColumnSet> reservoir = reservoirs.get(s);
                            long position = seen[s]++;
                            if (reservoir.size() < perStratum) {
                                reservoir.add(column);
                            } else {
                                long slot = random.nextLong(position + 1);
                                if (slot < perStratum) {
                                    reservoir.set((int) slot, column);
                                }
                            }
                        }
                    }
                }
            }
        }
        List<Sampled> sample = new ArrayList<>();
        for (int s = 0; s < STRATA.size(); s++) {
            for (ColumnSet column : reservoirs.get(s)) {
                sample.add(new Sampled(STRATA.get(s), column));
            }
        }
        return sample;
    }
}
