package it.uniroma3.idd.joinsearch.lucene;

import it.uniroma3.idd.joinsearch.data.ValueNormalizer;
import org.apache.lucene.analysis.Analyzer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CellAnalyzersTest {

    private static Set<String> tokens(Analyzer analyzer, String... cells) {
        return CellAnalyzers.tokens(analyzer, List.of(cells));
    }

    @ParameterizedTest
    @ValueSource(strings = {"  La  SPEZIA\n", "Milano (MI)", "Forlì", "1–2", "-5", "NA", "", "—",
            "N/A", "- - -", "??", "Unknown", "Ro​ma", "23x15px Norway", "✔"})
    void lightIsEquivalentToTheCurrentNormalizer(String cell) {
        assertEquals(ValueNormalizer.toSet(List.of(cell)), tokens(CellAnalyzers.LIGHT, cell));
    }

    @ParameterizedTest
    @CsvSource({"La  SPEZIA,la spezia,la spezia", "23x15px Norway,norway,norway", "Milano (MI),milano mi,milano",
            "Forlì,forli,forli", "Wuhan Zall !Wuhan Zall (C),wuhan zall,wuhan zall",
            "'St. John''s',st john s,st john s", "Roma[1],roma 1,roma",
            "1–2,1–2,1–2", "'1,234','1,234','1,234'", "(1–2),(1–2),(1–2)",
            "(Untitled),untitled,untitled"})
    void deepCleaning(String cell, String deep, String withoutNotes) {
        assertEquals(Set.of(deep), tokens(CellAnalyzers.DEEP, cell));
        assertEquals(Set.of(withoutNotes), tokens(CellAnalyzers.DEEP_NO_NOTES, cell));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "—", "n/a", "TBA", "23x15px"})
    void nullCellsProduceNoToken(String cell) {
        assertEquals(Set.of(), tokens(CellAnalyzers.DEEP, cell));
        assertEquals(Set.of(), tokens(CellAnalyzers.DEEP_NO_NOTES, cell));
        assertEquals(Set.of(), tokens(CellAnalyzers.CLEAN, cell));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Czerniak, KonradKonrad Czerniak|konrad czerniak",
            "Phelps, MichaelMichael Phelps (USA)|michael phelps",
            "File:Dagger-14-plain.png Ian Rush|ian rush",
            "Ian Rush File:Dagger-14-plain.png|ian rush",
            "Milano (MI)|milano",
            "Rossi, Mario|rossi mario",
            "Smith, John Jones|smith john jones",
            "Lincoln, Nebraska|lincoln nebraska",
            "1–2|1–2"})
    void hiddenWikipediaTextIsRemoved(String cell, String expected) {
        assertEquals(Set.of(expected), tokens(CellAnalyzers.CLEAN, cell));
    }

    @ParameterizedTest
    @ValueSource(strings = {"La Spezia", "Milano (MI)", "Forlì", "Wuhan Zall !Wuhan Zall (C)", "23x15px Norway",
            "'St. John''s'", "Roma[1]", "1–2", "(1–2)"})
    void cleanMatchesDeepNoNotesWithoutHiddenText(String cell) {
        assertEquals(tokens(CellAnalyzers.DEEP_NO_NOTES, cell), tokens(CellAnalyzers.CLEAN, cell));
    }

    @Test
    void longCellsStayWhole() {
        String cell = "parola ".repeat(1000).strip();
        assertEquals(Set.of(cell), tokens(CellAnalyzers.CLEAN, cell));
    }

    @Test
    void vowelSignsOfOtherScriptsArePreserved() {
        assertEquals(Set.of("हिन्दी"),
                tokens(CellAnalyzers.DEEP, "हिन्दी"));
    }

    @Test
    void standardAnalyzerSplitsValues() {
        assertEquals(Set.of("la", "spezia"), tokens(CellAnalyzers.WORDS, "La Spezia"));
    }
}
