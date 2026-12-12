package it.uniroma3.idd.joinsearch.search;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Comportamento richiesto a ogni implementazione della ricerca top-k. I valori attesi degli esempi
 * sono scritti a mano, non calcolati dal codice.
 */
public abstract class TopKOverlapSearcherContract {

    protected abstract TopKOverlapSearcher build(List<ColumnSet> collection) throws IOException;

    protected static ColumnSet set(String id, String... tokens) {
        return new ColumnSet(id, "T-" + id, "P-" + id, new LinkedHashSet<>(List.of(tokens)));
    }

    protected static Query query(String... tokens) {
        return new Query(new LinkedHashSet<>(List.of(tokens)), null, null);
    }

    private static List<SearchResult> results(Object... idsAndOverlaps) {
        List<SearchResult> out = new ArrayList<>();
        for (int i = 0; i < idsAndOverlaps.length; i += 2) {
            out.add(new SearchResult((String) idsAndOverlaps[i], (Integer) idsAndOverlaps[i + 1]));
        }
        return out;
    }

    /** La collezione dell'esempio MergeList delle slide, ricostruita dalle tre posting list. */
    protected static List<ColumnSet> slideCollection() {
        Map<String, Set<String>> sets = new TreeMap<>();
        Map<String, List<Integer>> postings = Map.of(
                "roma", List.of(1, 2, 4, 11, 31, 45, 73, 74),
                "la spezia", List.of(1, 22, 34, 35, 36, 73, 83, 92),
                "milano", List.of(1, 5, 6, 9, 11, 40, 45, 73));
        postings.forEach((token, xs) ->
                xs.forEach(x -> sets.computeIfAbsent("X" + x, i -> new HashSet<>()).add(token)));
        List<ColumnSet> out = new ArrayList<>();
        sets.forEach((id, tokens) -> out.add(new ColumnSet(id, "T-" + id, "P-" + id, tokens)));
        return out;
    }

    protected static final Query SLIDE_QUERY = query("roma", "la spezia", "milano", "vienna");

    // --- Esempi delle slide ---

    @Test
    void slideMergeListExample() throws IOException {
        TopKOverlapSearcher s = build(slideCollection());
        assertEquals(results("X1", 3, "X73", 3), s.search(SLIDE_QUERY, 2));
        assertEquals(results("X1", 3, "X73", 3, "X11", 2, "X45", 2), s.search(SLIDE_QUERY, 4));
        List<SearchResult> all = s.search(SLIDE_QUERY, 100);
        assertEquals(18, all.size());
        assertTrue(all.subList(4, 18).stream().allMatch(r -> r.overlap() == 1));
    }

    @Test
    void slideProbeSetExample() throws IOException {
        TopKOverlapSearcher s = build(List.of(set("X1", "v1", "v100", "v200"), set("X2", "v2", "v5"),
                set("X3", "v2"), set("X4", "v2", "v100", "v101")));
        assertEquals(results("X1", 3, "X4", 2), s.search(query("v1", "v2", "v100", "v200"), 2));
    }

    // --- Tabelle ad hoc ---

    @Test
    void adHocTables() throws IOException {
        List<ColumnSet> sets = AdHocTables.load();
        TopKOverlapSearcher s = build(sets);
        Query q = Query.ofColumn(AdHocTables.column(sets, "citta#0"));
        assertEquals(results("province#1", 6, "musei#1", 5, "squadre#1", 5, "aeroporti#1", 3,
                "squadre#0", 2, "cantanti#1", 1, "capitali#0", 1), s.search(q, 100));
        assertEquals(results("province#1", 6, "musei#1", 5), s.search(q, 2));
    }

    @Test
    void sameEntitiesInDifferentFormatsAreNotFound() throws IOException {
        List<ColumnSet> sets = AdHocTables.load();
        Query q = Query.ofColumn(AdHocTables.column(sets, "aziende#1"));
        assertEquals(results("province#0", 3), build(sets).search(q, 10));
    }

    @Test
    void queryFromRawValuesIsNormalizedLikeTheIndex() throws IOException {
        Query q = Query.ofValues(List.of("ROMA ", "roma", "Firenze", "\u2014", "", "N/A"));
        assertEquals(2, q.tokens().size());
        List<SearchResult> found = build(AdHocTables.load()).search(q, 3);
        assertEquals(results("citta#0", 2, "musei#1", 2, "province#1", 2), found);
    }

    // --- Casi limite ---

    @Test
    void emptyQueryAndUnknownTokensReturnNothing() throws IOException {
        TopKOverlapSearcher s = build(slideCollection());
        assertEquals(List.of(), s.search(query(), 5));
        assertEquals(List.of(), s.search(query("vienna", "oslo"), 5));
    }

    @Test
    void emptyCollectionReturnsNothing() throws IOException {
        assertEquals(List.of(), build(List.of()).search(query("roma"), 5));
    }

    @Test
    void kMustBePositive() throws IOException {
        TopKOverlapSearcher s = build(slideCollection());
        assertThrows(IllegalArgumentException.class, () -> s.search(SLIDE_QUERY, 0));
        assertThrows(IllegalArgumentException.class, () -> s.search(SLIDE_QUERY, -1));
    }

    @Test
    void tiesAtTheLastPositionDoNotDependOnInsertionOrder() throws IOException {
        List<ColumnSet> sets = new ArrayList<>(List.of(set("c", "a"), set("a", "a"), set("b", "a"), set("d", "a", "b")));
        for (int i = 0; i < 10; i++) {
            Collections.shuffle(sets, new Random(i));
            assertEquals(results("d", 2, "a", 1), build(sets).search(query("a", "b"), 2));
        }
    }

    @Test
    void overlapIgnoresTheSizeOfX() throws IOException {
        Set<String> large = new HashSet<>(Set.of("a", "b"));
        for (int i = 0; i < 5000; i++) {
            large.add("z" + i);
        }
        TopKOverlapSearcher s = build(List.of(new ColumnSet("big", "t1", "p1", large), set("small", "a", "b")));
        assertEquals(results("big", 2, "small", 2), s.search(query("a", "b"), 5));
    }

    @Test
    void identicalColumnReachesFullOverlap() throws IOException {
        TopKOverlapSearcher s = build(List.of(set("x", "a", "b", "c"), set("copy", "a", "b", "c"), set("y", "c")));
        assertEquals(results("copy", 3, "x", 3), s.search(query("a", "b", "c"), 2));
    }

    @Test
    void excludesTableOrPageWithoutLosingOtherResults() throws IOException {
        ColumnSet q = new ColumnSet("t1#0", "t1", "page", Set.of("a", "b", "c"));
        TopKOverlapSearcher s = build(List.of(q,
                new ColumnSet("t1#1", "t1", "page", Set.of("a", "b")),
                new ColumnSet("t2#0", "t2", "page", Set.of("a", "c")),
                new ColumnSet("t3#0", "t3", "other", Set.of("b"))));
        assertEquals(results("t2#0", 2), s.search(Query.ofColumn(q), 1));
        assertEquals(results("t2#0", 2, "t3#0", 1), s.search(Query.ofColumn(q), 5));
        assertEquals(results("t3#0", 1), s.search(Query.ofColumnOutsidePage(q), 1));
    }

    @Test
    void tokensAreComparedExactly() throws IOException {
        TopKOverlapSearcher s = build(List.of(set("x", "la spezia", "forl\u00ec", "1\u20132", "\ud83c\uddee\ud83c\uddf9"),
                set("y", "spezia", "forli", "1-2")));
        assertEquals(results("x", 4), s.search(query("la spezia", "forl\u00ec", "1\u20132", "\ud83c\uddee\ud83c\uddf9"), 5));
    }

    // --- Collezioni casuali ---

    /** Token con frequenze sbilanciate come nel dataset: pochi comunissimi, molti rari. */
    private static Set<String> randomTokens(Random random, int vocabulary, int maxSize) {
        Set<String> tokens = new LinkedHashSet<>();
        int draws = random.nextInt(maxSize + 1);
        for (int i = 0; i < draws; i++) {
            tokens.add("v" + (int) (vocabulary * Math.pow(random.nextDouble(), 3)));
        }
        return tokens;
    }

    @Test
    void matchesTheFormalDefinitionOnRandomCollections() throws IOException {
        for (int seed = 0; seed < randomCollections(); seed++) {
            Random random = new Random(seed);
            int vocabulary = 1 + random.nextInt(60);
            List<ColumnSet> sets = new ArrayList<>();
            int n = random.nextInt(50);
            for (int i = 0; i < n; i++) {
                Set<String> tokens = randomTokens(random, vocabulary, 20);
                if (!tokens.isEmpty()) {
                    sets.add(new ColumnSet("c" + i, "t" + i / 3, "p" + i / 6, tokens));
                }
            }
            TopKOverlapSearcher searcher = build(sets);
            TopKOverlapSearcher oracle = new BruteForceSearcher(sets);
            for (int j = 0; j < 4; j++) {
                String page = j == 3 ? "p0" : null;
                Query q = new Query(randomTokens(random, vocabulary + 5, 25), j >= 2 ? "t1" : null, page);
                int k = 1 + random.nextInt(12);
                List<SearchResult> found = searcher.search(q, k);
                String context = "seed=" + seed + " query=" + j + " k=" + k;
                assertEquals(oracle.search(q, k), found, context);
                assertFormalDefinition(sets, q, k, found, context);
            }
        }
    }

    protected int randomCollections() {
        return 2000;
    }

    /** Verifica diretta della definizione delle slide, senza passare dall'oracolo. */
    private static void assertFormalDefinition(List<ColumnSet> sets, Query q, int k,
                                               List<SearchResult> found, String context) {
        Map<String, Integer> returned = new TreeMap<>();
        found.forEach(r -> returned.put(r.columnId(), r.overlap()));
        assertEquals(found.size(), returned.size(), "risultati ripetuti, " + context);
        int worst = returned.values().stream().mapToInt(Integer::intValue).min().orElse(0);
        int eligible = 0;
        for (ColumnSet x : sets) {
            Set<String> common = new HashSet<>(x.tokens());
            common.retainAll(q.tokens());
            boolean excluded = q.excludes(x.tableId(), x.page());
            if (!common.isEmpty() && !excluded) {
                eligible++;
            }
            if (returned.containsKey(x.columnId())) {
                assertTrue(!excluded && !common.isEmpty(), context);
                assertEquals(common.size(), returned.get(x.columnId()), context);
            } else if (!excluded && found.size() == k) {
                assertTrue(common.size() <= worst, context);
            }
        }
        assertEquals(Math.min(k, eligible), found.size(), context);
    }
}
