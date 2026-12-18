package it.uniroma3.idd.joinsearch.eval;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MetricsTest {

    /** Rilevanti {a, c, z}: trovati in posizione 1 e 3, il terzo mai. Valori calcolati a mano. */
    @Test
    void precisionRecallAndAveragePrecision() {
        double[] m = EffectivenessExperiment.metrics(List.of("a", "b", "c", "d"), Set.of("a", "c", "z"));
        assertArrayEquals(new double[] {1, 2 / 5.0, 2 / 10.0, 2 / 20.0, 1 / 3.0, 2 / 3.0, 2 / 3.0, 2 / 3.0,
                (1 + 2 / 3.0) / 3}, m, 1e-12);
    }

    @Test
    void noRelevantColumns() {
        assertArrayEquals(new double[9], EffectivenessExperiment.metrics(List.of("a"), Set.of()));
    }

    @Test
    void median() {
        assertEquals(2, LatencyExperiment.median(new double[] {9, 1, 2}));
        assertEquals(1.5, LatencyExperiment.median(new double[] {2, 1}));
    }
}
