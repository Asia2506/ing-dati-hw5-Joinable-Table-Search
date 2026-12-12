package it.uniroma3.idd.joinsearch.search;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InMemoryMergeListTest extends TopKOverlapSearcherContract {

    @Override
    protected TopKOverlapSearcher build(List<ColumnSet> collection) {
        return new InMemoryMergeList(collection);
    }

    @Test
    void readsEveryPostingOfTheQueryTokens() {
        MergeListExecution e = new InMemoryMergeList(slideCollection()).execute(SLIDE_QUERY, 2);
        assertEquals(24, e.postingsRead());
        assertEquals(18, e.candidates());
    }

    /** Esercizi 1 e 2 delle slide: posting letti da MergeList per Q = {v2, v4, v5, v7}. */
    @Test
    void slideExercises() {
        Query q = query("v2", "v4", "v5", "v7");
        InMemoryMergeList first = new InMemoryMergeList(List.of(set("X1", "v3"),
                set("X2", "v1", "v2", "v3", "v5", "v6", "v8"), set("X3", "v1", "v2", "v3", "v6", "v8"),
                set("X4", "v1", "v2", "v4", "v5", "v6", "v7", "v8")));
        assertEquals(3 + 1 + 2 + 1, first.execute(q, 1).postingsRead());
        assertEquals(List.of(new SearchResult("X4", 4)), first.search(q, 1));

        InMemoryMergeList second = new InMemoryMergeList(List.of(set("X1", "v3", "v4", "v5", "v7", "v8"),
                set("X2", "v1", "v4", "v5", "v6", "v7"), set("X3", "v2", "v4", "v7"),
                set("X4", "v2", "v4", "v5", "v7")));
        assertEquals(2 + 4 + 3 + 4, second.execute(q, 1).postingsRead());
        assertEquals(List.of(new SearchResult("X4", 4)), second.search(q, 1));
    }
}
