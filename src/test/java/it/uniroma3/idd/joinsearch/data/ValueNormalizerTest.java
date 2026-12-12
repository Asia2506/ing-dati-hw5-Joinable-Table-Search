package it.uniroma3.idd.joinsearch.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValueNormalizerTest {

    @Test
    void normalizesCaseSpacesAndUnicodeForms() {
        assertEquals("la spezia", ValueNormalizer.normalize("  La\u00a0 SPEZIA\n"));
        assertEquals("caf\u00e9", ValueNormalizer.normalize("Cafe\u0301"));
        assertEquals("roma", ValueNormalizer.normalize("Ro\u200bma"));
    }

    @Test
    void keepsPunctuationAndAccents() {
        assertEquals("1\u20132", ValueNormalizer.normalize("1\u20132"));
        assertEquals("forl\u00ec", ValueNormalizer.normalize("Forl\u00ec"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\u2014", "-", "- - -", "N/A", "??", "Unknown", "\u2212", "..."})
    void recognizesNulls(String text) {
        assertTrue(ValueNormalizer.isNull(ValueNormalizer.normalize(text)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "NA", "\u2714", "0\u20130", "%", "-5"})
    void doesNotDiscardRealValues(String text) {
        assertFalse(ValueNormalizer.isNull(ValueNormalizer.normalize(text)));
    }

    @Test
    void columnBecomesASetOfDistinctNonNullValues() {
        assertEquals(Set.of("roma", "milano"),
                ValueNormalizer.toSet(List.of("Roma", "roma ", "", "\u2014", "Milano")));
    }
}
