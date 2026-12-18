package it.uniroma3.idd.joinsearch.data;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TokenizationTest {

    private static final List<String> NONE = List.of();

    private static Table.Column column(int index, List<String> values, List<List<String>> links) {
        return new Table.Column(index, "", values, links);
    }

    private static Table table(Table.Column... columns) {
        int rows = columns[0].values().size();
        return new Table("t", "p", 0, rows + 1, 1, List.of(columns));
    }

    @Test
    void textVariants() {
        Table.Column c = column(0, List.of("Roma", "ROMA", "—", "", "23x15px Norway"),
                List.of(NONE, NONE, NONE, NONE, NONE));
        Table t = table(c);
        assertEquals(Set.of("Roma", "ROMA", "—", "23x15px Norway"), Tokenization.RAW.tokens(t, c));
        assertEquals(Set.of("roma", "—", "23x15px norway"), Tokenization.WITH_PLACEHOLDERS.tokens(t, c));
        assertEquals(Set.of("roma", "23x15px norway"), Tokenization.STANDARD.tokens(t, c));
        assertEquals(Set.of("roma", "norway"), Tokenization.NO_ICONS.tokens(t, c));
    }

    @Test
    void spansKeepOnlyTheLeftmostCell() {
        Table.Column left = column(0, List.of("Labour", "Turnout"), List.of(NONE, NONE));
        Table.Column right = column(1, List.of("Rossi", "Turnout"), List.of(NONE, NONE));
        Table t = table(left, right);
        assertEquals(Set.of("labour", "turnout"), Tokenization.NO_SPANS.tokens(t, left));
        assertEquals(Set.of("rossi"), Tokenization.NO_SPANS.tokens(t, right));
    }

    @Test
    void spansAreNotGuessedWhenRowsAreNotAligned() {
        Table.Column left = column(0, List.of("a", "b"), List.of(NONE, NONE));
        Table.Column incomplete = column(1, List.of("a"), List.of(NONE));
        assertEquals(Set.of("a"), Tokenization.NO_SPANS.tokens(table(left, incomplete), incomplete));
    }

    @Test
    void entitiesComeFromCellsWithExactlyOneLink() {
        assertEquals("alizée", Tokenization.entity(List.of("Aliz%C3%A9e#Biography")));
        assertEquals("rome a+b 100%", Tokenization.entity(List.of("Rome_A+B_100%")));
        assertEquals("", Tokenization.entity(List.of("Charles_King", "United_States")));
        assertEquals("", Tokenization.entity(List.of("Special:BookSources/123")));
        assertEquals("", Tokenization.entity(NONE));
        Table.Column c = column(0, List.of("Capitale", "—"), List.of(List.of("Rome"), List.of("Paris")));
        assertEquals(Set.of("rome"), Tokenization.ENTITIES.tokens(table(c), c));
    }
}
