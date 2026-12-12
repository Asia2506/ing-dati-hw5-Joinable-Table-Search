package it.uniroma3.idd.joinsearch.search;

import java.util.List;

/**
 * Esito di una ricerca MergeList con il suo costo.
 *
 * @param postingsRead posting letti, cioè la somma delle lunghezze delle liste dei token di Q
 * @param candidates   insiemi con almeno un token in comune, cioè la dimensione di set2count
 */
public record MergeListExecution(List<SearchResult> results, long postingsRead, int candidates) {}
