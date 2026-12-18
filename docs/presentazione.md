# Presentazione: scaletta per 20 minuti e copione della demo

Numeri e grafici vengono da [relazione.md](relazione.md), `results/stats/` e `results/eval/`.

## Scaletta

| # | Tempo | Slide | Messaggio | Materiale |
|---|---|---|---|---|
| 1 | 1' | Titolo e problema | Data una colonna, trovare quelle con cui fare join | Esempio "Home city" della Serie A |
| 2 | 1' | Modello | Colonna = insieme, cella = token, join = overlap top-k | Definizione formale |
| 3 | 1' | Il dataset | 550.271 tabelle piccole: mediana 10 righe, 4 colonne | `01_rows`, `02_columns` |
| 4 | 1' | Valori distinti e nulli | Mediana 6 valori: l'overlap pieno per caso è facile | `03_distinct`, `04_nulls` |
| 5 | 1' | Posting list | Il 79% dei token è unico, `turnout` sta in 342.040 colonne | `05_posting_lists`, `06_top_tokens` |
| 6 | 2' | Sfide sui dati | Intestazioni, nulli mascherati, colspan, icone, testo nascosto di Wikipedia | Tabella della sezione 4 |
| 7 | 2' | MergeList su Lucene | Lucene dà dizionario e posting list, il conteggio è nostro | Schema: cella → `CustomAnalyzer` → token → liste → set2count → heap |
| 8 | 1' | Correttezza | Tabelle ad hoc, poi 200 query reali su 200 identiche al calcolo esatto | Tabella della sezione 5 |
| 9 | 2' | E2: efficacia | Primo risultato rilevante nell'83% dei casi; CR@10 0,81 | `e2_effectiveness`, controllo manuale |
| 10 | 1' | E3: ablazione | Il `CustomAnalyzer` porta la MAP@20 da 0,69 a 0,77 | `e3_ablation` |
| 11 | 1' | E4: costo | La latenza segue i posting letti, R² 0,94 | `e4_cost` |
| 12 | 1' | E5 ed E6 | Scala bene; sopra 100 K posting conviene saltare | `e5_scalability`, `e6_comparison` |
| 13 | 4' | **Demo** | | Copione qui sotto |
| 14 | 1' | Conclusioni | Ottimo primo filtro, non distingue un join da una coincidenza | Sezione 8 |

Se il tempo stringe, tagliare la 10 e unire la 3 con la 4.

## Copione della demo (4 minuti)

**Prima di iniziare:** aprire la sessione qualche minuto prima e lanciare una ricerca qualsiasi, perché la prima è sempre più lenta. Allargare la finestra del terminale.

```powershell
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=it.uniroma3.idd.joinsearch.SearchCli" "-Dexec.args=search"
```

**1. Guardare una tabella (30 secondi).**

```text
page Serie_A
```

«Queste sono le colonne di una tabella della pagina Serie A. Partiamo da "Home city".»

**2. Un join utile (1 minuto).**

```text
k 5
outside Serie_A#2.1_2#1
```

«Escludiamo la pagina di partenza. Al terzo e quarto posto ci sono gli stadi italiani e i codici postali: 14 città su 16. Sono tabelle di argomento diverso, con colonne chiamate "Location" e "Province": cercando per parole chiave non le avremmo trovate.»

**3. Overlap pieno, join inutile (1 minuto).**

```text
values 1–3; 2–1; 4–0; 4–2
```

«Overlap del 100% con tabelle di campionati inglesi dell'Ottocento. L'algoritmo è corretto, ma sono punteggi: il join non ha senso. È il limite della misura, non dell'implementazione.»

Attenzione: il trattino è `–` (en dash), non `-`. Conviene incollare il comando.

**4. Una query piccola e costosa (1 minuto).**

```text
values Conservative; Labour; Turnout
```

«Tre soli valori, ma quasi 500.000 posting letti: confrontate il tempo con la ricerca precedente. È ciò che E4 misura: conta la frequenza dei token, non il loro numero.»

**5. Una proposta dal pubblico (30 secondi).**

```text
values France; Germany; Italy
```

I valori devono essere in inglese e separati da punto e virgola. Uscire con `exit`.

**Piano di riserva:** se il programma non parte, mostrare l'output salvato in precedenza. Prepararlo prima della presentazione.

## Domande probabili

**Perché non `StandardAnalyzer`?** Divide in parole, mentre un join confronta valori interi. L'abbiamo misurato: nei primi 20 trova circa quanto il nostro analyzer, ma P@1 e MAP@20 sono più basse e legge 55 volte più posting.

**Cos'è il "testo nascosto"?** Wikipedia ordina alcune tabelle con chiavi invisibili, come "Czerniak, Konrad" davanti a "Konrad Czerniak". Nel dataset la chiave finisce attaccata al testo, e la cella diventa `Czerniak, KonradKonrad Czerniak`: diversa dallo stesso nome in un'altra tabella. Toglierla vale +0,03 di MAP@20.

**Perché Capped Recall e non Precision@10 o Recall@20?** Perché qui le metriche classiche non possono arrivare a 1: 184 query su 332 hanno meno di 10 colonne rilevanti, 108 ne hanno più di 20. CR@k divide per ciò che era possibile trovare, quindi 1 significa risultato perfetto. I valori classici sono comunque nella relazione: P@10 0,49 su un massimo di 0,61, Recall@20 0,63 su 0,78.

**0,81 è un buon valore?** Non ci sono altri sistemi valutati sugli stessi dati. Il confronto possibile è interno: la pulizia leggera ottiene 0,74.

**Perché non usare direttamente `BooleanQuery`?** La consegna chiede MergeList, e la usiamo come confronto. Restituisce gli stessi risultati: è più veloce sulle query con liste lunghe, più lenta su quelle con liste corte.

**Perché un array e non la hash map delle slide?** È la stessa struttura logica. I documenti sono numerati da 0 a n−1, quindi il numero fa da indice: si evita l'hashing al costo di 9 MB fissi.

**L'overlap di MergeList è sempre esatto: cosa misura allora E2?** Non se il conteggio è giusto (quello è E1), ma se le colonne trovate sono davvero collegate a quella di partenza.

**La ground truth non è circolare, visto che link e testo stanno nella stessa cella?** In parte sono correlati, ma non coincidono: in un campione, per le celle con un solo link, il testo differiva dal titolo della pagina nel 62% dei casi. L'algoritmo non usa mai i link.

**Perché non la similarità di Jaccard?** Penalizza le colonne grandi: una tabella completa di città varrebbe meno di una piccola con lo stesso overlap. Per arricchire i dati interessa quanta parte di Q viene coperta.

**Perché non ProbeSet?** Non era richiesto. I risultati di E6 indicano dove servirebbe: le query con oltre 100.000 posting, circa il 20% del nostro campione.
