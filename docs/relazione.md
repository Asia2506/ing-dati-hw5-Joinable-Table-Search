# Joinable Table Search con MergeList e Apache Lucene

Ingegneria dei Dati, Homework 5. Università degli Studi Roma Tre, a.a. 2026/2027.

Gruppo: *[nomi e matricole]*. Codice: <https://github.com/Asia2506/ing-dati-hw5-Joinable-Table-Search>

## 1. In sintesi

Data una colonna, il sistema trova le k colonne con più valori in comune tra i 2,35 milioni di colonne non vuote del dataset `tables` (550.271 tabelle di Wikipedia). L'algoritmo è MergeList, realizzato sulle posting list di Apache Lucene.

- **È corretto.** Su 200 query reali i primi 10 risultati coincidono sempre con il calcolo esatto.
- **È veloce.** La latenza mediana è 0,20 ms e il 95° percentile 3,0 ms, circa 10.000 volte meno di una scansione completa.
- **È utile, con un limite di principio.** Il primo risultato è rilevante nell'83% delle query valutabili. Punteggi, date e testi liberi producono però overlap alti e privi di senso.
- **Il punto debole sono i token frequenti.** Oltre 100.000 posting MergeList è circa 13 volte più lento del motore di Lucene, che può saltare i candidati senza speranza. È la stessa motivazione di ProbeSet.

## 2. Problema e modello

Dati un insieme Q e una collezione Ω, si cerca una sotto-collezione ω di al più k insiemi tale che ogni X ∈ ω abbia |Q ∩ X| > 0 e nessun insieme escluso abbia un overlap maggiore del k-esimo.

| Concetto | Realizzazione |
|---|---|
| Insieme X | Valori distinti di una colonna: un documento Lucene |
| Token | Valore **intero** della cella, ripulito da un `CustomAnalyzer`: un solo termine per cella |
| Posting list | Elenco dei documenti (colonne) che contengono il token |
| set2count | Array di contatori indicizzato dal documento |

Si usa il valore intero, non le singole parole, perché un join confronta valori.

La definizione formale ammette qualsiasi scelta tra colonne a pari merito. Qui si restituiscono esattamente k risultati e i pareggi si risolvono per identificatore, così il risultato è unico. L'esempio "Top-2" delle slide restituisce invece quattro insiemi, cioè i primi due *livelli* di overlap.

## 3. Il dataset

| Statistica | Media | Mediana | p95 | Massimo |
|---|---|---|---|---|
| Righe per tabella | 18,2 | 10 | 57 | 6.102 |
| Colonne per tabella | 4,4 | 4 | 7 | 28.999 |
| Valori nulli per tabella | 9,0 | 1 | 32 | 14.284 |
| Valori distinti per colonna | 10,5 | 6 | 32 | 5.989 |

![Righe per tabella](../results/stats/01_rows.png)
![Colonne per tabella](../results/stats/02_columns.png)
![Valori distinti per colonna](../results/stats/03_distinct.png)
![Valori nulli per tabella](../results/stats/04_nulls.png)

I valori distinti e le posting list sono calcolati dopo una pulizia leggera (minuscole, spazi, nulli), prima dell'analyzer della sezione 4: descrivono il dataset, non l'indice finale.

Cosa ne segue per l'algoritmo:

- **Gli insiemi sono piccoli.** Con una mediana di 6 valori è facile raggiungere un overlap del 100% per caso.
- **Le posting list sono molto sbilanciate.** Il 78,8% dei 9,3 milioni di token compare in una sola colonna, ma `turnout` compare in 342.040.
- **Ci sono molte copie.** Il 34% delle colonne non vuote ha almeno una colonna identica altrove.
- **Il dataset è già filtrato.** Nessuna tabella ha meno di 4 righe e quasi nessuna ha meno di 3 colonne.

![Lunghezza delle posting list](../results/stats/05_posting_lists.png)
![Token più frequenti](../results/stats/06_top_tokens.png)

## 4. Sfide tecniche e metodologiche

**Dati sporchi.**

| Problema | Esempio | Scelta |
|---|---|---|
| `isHeader` non basta a trovare l'intestazione | Righe "Totale" e chiavi di riga marcate `<th>` | È intestazione solo il blocco iniziale di righe interamente header |
| `maxDimensions` inaffidabile | 562 tabelle incoerenti | Dimensioni ricalcolate dalle coordinate |
| Valori mancanti mascherati | `—`, `n/a`, `unknown` | Trattati come nulli; `na` no, perché può essere un valore vero |
| Celle unite replicate | "Turnout, Turnout, Turnout, 31,523" | Conservate, effetto misurato in E3 |
| Residui di icone | `23x15px Norway` | Rimossi |
| Stessa entità scritta in modi diversi | `Milano (MI)`, `Forlì` e `Forli` | Parentesi, accenti e punteggiatura ignorati |
| Testo nascosto di Wikipedia nel testo della cella | `Czerniak, KonradKonrad Czerniak` (chiave di ordinamento), `File:Dagger-14-plain.png` | Rimosso |

**L'analyzer.** Un join confronta valori interi: `StandardAnalyzer` divide in parole, mentre `KeywordAnalyzer` tiene intera la cella ma non la pulisce. Il sistema usa un `CustomAnalyzer` fatto di componenti standard:

1. `KeywordTokenizer`: una cella produce un solo token;
2. minuscole, spazi uniformi, scarto dei nulli;
3. rimozione dei residui di icone e del testo nascosto di Wikipedia: chiavi di ordinamento (`Czerniak, KonradKonrad Czerniak` diventa `konrad czerniak`) e nomi di file delle icone;
4. rimozione di parentesi, accenti e punteggiatura, solo se il valore contiene lettere: `1–2` resta un punteggio.

Il prezzo è che valori diversi possono coincidere, come "Mercury (planet)" e "Mercury (element)". E3 mostra che il bilancio è positivo.

**Scala.** Il file JSON è di 15,3 GB. La lettura è in streaming, salta `innerHTML` e lavora in parallelo: 34 secondi. Un formato binario da 1,5 GB evita di rileggere il JSON a ogni esperimento.

**Algoritmo.** Lucene fornisce dizionario e posting list; conteggio e selezione sono implementati da noi. Tre scelte contano per le prestazioni:

- *Array al posto della hash map.* Conta senza hashing; costa circa 9 MB fissi per istanza.
- *Heap di k elementi al posto dell'ordinamento.* O(C log k) invece di O(C log C), con lo stesso risultato.
- *Indice ordinato per identificatore in un solo segmento.* I pareggi si risolvono senza altre letture. In cambio, aggiungere tabelle richiede di ricostruire l'indice.

**Metodo.** Non esiste una ground truth dei join sensati. La soluzione adottata è in E2.

## 5. Correttezza su tabelle costruite ad hoc

Otto tabelle scritte a mano, con risultati attesi calcolati a mano. Cercando la colonna `citta.Citta` (6 valori):

| Risultato | Overlap | Caso coperto |
|---|---|---|
| `province.Capoluogo` | 6 | Maiuscole e spazi diversi |
| `musei.Citta`, `squadre.Citta` | 5 | Pari merito, duplicati |
| `aeroporti.Citta` | 3 | Valori nulli |
| `cantanti.Luogo` | 2 | "Milano (MI)" riconosciuto come "Milano" |
| `squadre.Squadra` | 2 | Overlap accidentale: Roma e Napoli come squadre |
| `capitali.Capitale` | 1 | Solo Roma in comune |
| `aziende.Prov` | assente | Stesse entità in altro formato (RM, MI, TO) |

La stessa serie di test è superata da quattro implementazioni: brute force, MergeList in memoria, MergeList su Lucene e `BooleanQuery`. Comprende gli esempi e gli esercizi delle slide, i casi limite e collezioni casuali generate con seme fisso (2.000 per le prime due implementazioni, 500 per quelle su Lucene). Per verificare i test stessi, abbiamo introdotto sei errori deliberati in MergeList: tutti rilevati.

## 6. Valutazione sperimentale

**Ambiente.** Windows 11, 16 thread logici, 32 GB di RAM, JDK 26, Lucene 10.6.1.

**Protocollo dei tempi.** PC collegato alla corrente (a batteria le latenze risultano circa 2,5 volte più alte), un solo thread per le query, indice nella cache del sistema operativo, un giro completo di riscaldamento, poi 5 ripetizioni in ordine casuale (in ordine fisso per E3). Per ogni query si usa la mediana. I semi sono fissi.

### E1. Correttezza sul dataset reale

- **Obiettivo:** verificare che i risultati siano esatti anche su scala reale, indicizzazione compresa.
- **Setup:** 200 query, 40 per ciascuna fascia di |Q| (2-5, 6-10, 11-50, 51-200, >200), k = 10. Il confronto è con una scansione completa che non usa l'indice.
- **Metrica:** percentuale di query con lista identica (colonne, overlap e ordine).
- **Risultato:** **200 su 200**, sia per MergeList sia per `BooleanQuery`.

### E2. Efficacia

- **Obiettivo:** capire se un overlap alto indica davvero un join sensato.
- **Ground truth:** molte celle hanno un link a Wikipedia, che identifica l'entità a prescindere dal testo. Y è rilevante per Q se contiene almeno il 50% delle entità di Q. L'algoritmo non vede i link. Si considerano solo le celle con un unico link, perché con più link l'entità è ambigua.
- **Query:** 500 colonne chiave, estratte dalle 82.680 con almeno 10 valori, 10 entità e l'80% di celle con un link. L'intera pagina della query è esclusa dai risultati.
- **Metriche:** tutte vanno da 0 a 1, e 1 è sempre raggiungibile. Si calcolano sulle query con almeno una colonna rilevante.

| Metrica | Cosa misura |
|---|---|
| P@1 | Quota di query in cui il primo risultato è rilevante |
| Capped Recall@k (CR@k) | Rilevanti trovati nei primi k, divisi per min(k, rilevanti esistenti) |
| MAP@20 | Come CR@20, ma i rilevanti in fondo alla classifica contano meno |

Precision@10 e Recall@20 classiche non sono adatte qui: una query con una sola colonna rilevante ha P@10 massima 0,10, una con 100 ha Recall@20 massima 0,20. Il loro valore dipende quindi dal dataset oltre che dal sistema. CR@k corregge entrambi i casi ed è usata anche dal benchmark BEIR. È stata scelta dopo aver visto i primi risultati, quindi riportiamo anche i valori classici.

| Soglia | Query valutabili | P@1 | CR@10 | CR@20 | MAP@20 |
|---|---|---|---|---|---|
| 30% | 404 | 0,82 | 0,79 | 0,79 | 0,75 |
| **50%** | **332** | **0,83** | **0,81** | **0,82** | **0,77** |
| 80% | 187 | 0,85 | 0,85 | 0,87 | 0,80 |

![Efficacia](../results/eval/e2_effectiveness.png)

- **Nei primi 10 risultati compare in media l'81% dei rilevanti che potevano starci.** In 220 query su 332 (66%) il risultato è perfetto, in 36 (11%) non c'è nessun rilevante.
- **Il risultato si conferma su altre 500 query** estratte in modo indipendente (324 valutabili): P@1 0,81, CR@10 0,78, CR@20 0,79, MAP@20 0,74.
- **Valori classici** (soglia 50%): P@10 0,49 su un massimo di 0,61; Recall@20 0,63 su un massimo di 0,78.

**Cosa manca per arrivare a 1.** Scomposizione dei 18 punti persi in CR@20, media sulle 332 query:

| Causa | Punti persi (arrotondati) |
|---|---|
| Nessun valore in comune nel testo, pur con le stesse entità | 5,5 |
| Superata da altre colonne con overlap uguale o maggiore | 7 |
| Testo in gran parte diverso | 6 |

Quasi due terzi della perdita dipendono da entità scritte in modo diverso, che un confronto esatto tra valori non può riconoscere. *(Analisi una tantum, non inclusa nel codice consegnato.)*

**Controllo manuale.** Abbiamo giudicato 54 coppie (i primi 3 risultati di 18 query) prima di guardare le etichette automatiche.

| Gruppo | Coppie | Join sensati | Primo risultato sensato |
|---|---|---|---|
| Query di E2 | 30 | 26 (87%) | 9 su 10 |
| Colonne qualsiasi con almeno 5 valori | 24 | 14 (58%) | 5 su 8 |

- **La ground truth automatica è prudente.** Tutte le 10 coppie che segna come rilevanti sono sensate, ma ne scarta 16 altrettanto sensate. I valori di E2 sono quindi da leggere come una stima per difetto.
- **Le colonne qualsiasi vanno peggio.** Gli errori sono punteggi di partite, numeri di gol e titoli uguali per caso.

> **Nota.** I giudizi sono stati proposti con l'assistenza di un modello linguistico (Claude) e poi verificati dal gruppo coppia per coppia: il gruppo li ha confermati tutti e 54, annotando i casi dubbi. Giudizi e note sono in `results/eval/manual_judgments.csv`; il foglio compilato dal gruppo, con i collegamenti alle pagine Wikipedia e il confronto con i giudizi proposti, è `results/eval/revisione_giudizi.xlsx`. Il campione è piccolo, quindi le percentuali sono indicative; inoltre una verifica a partire da giudizi già formulati può esserne influenzata.

### E3. Ablazione della preparazione dei valori

- **Obiettivo:** misurare quanto conta ciascuna scelta e giustificare l'analyzer adottato.
- **Setup:** un indice per ogni variante; stesse query e stessa ground truth di E2 (soglia 50%). L'analyzer è stato scelto sulle query di E2 e su altre query esplorative; il campione "query nuove" (324 valutabili) è stato estratto dopo e serve da conferma. Fa eccezione l'ultima regola, la rimozione del testo nascosto: è nata da un'analisi degli errori su E2 ed è stata valutata anche sulle query nuove e su altri due campioni esplorativi, migliorando tutte le metriche in ciascuno. Per questa regola le query nuove non sono quindi una conferma indipendente.
- **Metriche:** MAP@20 e posting letti per query. La differenza è appaiata rispetto alla pulizia leggera, con intervallo di confidenza bootstrap al 95%.

| Variante | MAP@20 E2 | Differenza su E2 [95%] | Differenza su query nuove [95%] | Posting letti |
|---|---|---|---|---|
| Testo grezzo | 0,687 | −0,002 [−0,004; 0,000] | 0,000 [0,000; +0,001] | 6.742 |
| Leggera, segnaposto come valori | 0,688 | 0,000 | 0,000 | 7.130 |
| Pulizia leggera | 0,688 | | | 6.967 |
| Leggera senza repliche dei colspan | 0,685 | −0,003 [−0,008; 0,000] | −0,009 [−0,019; −0,002] | 4.985 |
| Leggera senza residui di icone | 0,706 | +0,018 [+0,008; +0,029] | +0,023 [+0,011; +0,037] | 7.756 |
| Custom, parentesi conservate | 0,720 | +0,031 [+0,017; +0,047] | +0,046 [+0,030; +0,064] | 8.374 |
| Custom, parentesi rimosse | 0,736 | +0,047 [+0,028; +0,068] | +0,061 [+0,038; +0,084] | 9.281 |
| **Custom, anche senza testo nascosto (sistema)** | **0,766** | **+0,078 [+0,052; +0,106]** | **+0,087 [+0,060; +0,113]** | 9.365 |
| `StandardAnalyzer` | 0,676 | −0,013 [−0,043; +0,018] | +0,045 [+0,013; +0,076] | 519.145 |

![Ablazione](../results/eval/e3_ablation.png)

- **Il Custom ha la MAP@20 migliore su entrambi i campioni**, leggendo circa un terzo di posting in più.
- **Togliere il testo nascosto aggiunge +0,031 di MAP@20** [+0,015; +0,048] rispetto al Custom con le sole parentesi rimosse (+0,026 [+0,013; +0,041] sulle query nuove), con l'1% di posting in più. Cambia il risultato di 21 query su 332: 19 migliorano, 2 peggiorano.
- **Minuscole, spazi e nulli da soli non cambiano l'efficacia** su queste query. Le colonne chiave con link sono già pulite: il risultato non si estende alle altre colonne.
- **`StandardAnalyzer` trova colonne simili ma le ordina peggio.** CR@20 è vicina a quella del sistema (0,79 contro 0,82 su E2; 0,80 contro 0,79 sulle query nuove), ma P@1 e MAP@20 sono più basse su entrambi i campioni e i posting letti sono 55 volte di più.
- **Togliere le repliche dei colspan** riduce il lavoro del 28%, ma sulle query nuove peggiora leggermente l'efficacia: le repliche sono state conservate.
- **Il punto di partenza dell'analyzer è la pulizia leggera stessa.** Un controllo non riportato in tabella riscrive la pulizia leggera con i componenti di Lucene (`CellAnalyzers.LIGHT`, variante `ANALYZER_LIGHT` nei risultati). P@1 è identica, MAP@20 differisce di 0,0002 su E2 e di 0 sulle query nuove; l'unica differenza è la normalizzazione Unicode NFKC, che Lucene non applica. Le differenze in tabella dipendono quindi dalle regole aggiunte, non dal passaggio a Lucene.

### E4. Costo della query

- **Obiettivo:** verificare il modello di costo delle slide, Σ L(fᵢ) sui token di Q.
- **Setup:** 1.000 query, 200 per fascia di |Q|, k = 10.
- **Metriche:** latenza (p50, p95, p99), posting letti, R² della regressione lineare.

| \|Q\| | p50 (µs) | p95 (µs) | p99 (µs) | Posting mediani |
|---|---|---|---|---|
| 2-5 | 102 | 2.955 | 3.712 | 13.272 |
| 6-10 | 260 | 3.701 | 3.874 | 37.129 |
| 11-50 | 76 | 2.432 | 3.143 | 2.006 |
| 51-200 | 150 | 812 | 2.463 | 920 |
| >200 | 455 | 1.972 | 3.715 | 2.554 |

![Costo della query](../results/eval/e4_cost.png)

- **Il modello è confermato.** I posting letti spiegano il 94% della varianza della latenza; |Q| da solo meno dell'1%.
- **Una query piccola può essere lenta.** Conta la frequenza dei token, non il loro numero: la fascia 6-10 ha la mediana dei posting più alta.
- **Sotto i 10.000 posting domina un altro termine.** Lì conta la ricerca dei token nel dizionario (R² 0,71 con |Q|, 0,08 con i posting). Il modello completo è 62 µs + 5,0 ns per posting + 1,0 µs per token, con R² 0,98.

### E5. Scalabilità

- **Obiettivo:** misurare come crescono tempi e spazio con |Ω|.
- **Setup:** indici sul 10, 25, 50 e 100% delle tabelle, con campioni annidati; le stesse 500 query, k = 10.
- **Metriche:** tempo di costruzione, dimensione, latenza.

| Colonne | Costruzione | Indice invertito | Totale su disco | Latenza media | p95 |
|---|---|---|---|---|---|
| 237.348 | 9,2 s | 27 MB | 62 MB | 135 µs | 397 µs |
| 588.645 | 14,3 s | 63 MB | 147 MB | 226 µs | 768 µs |
| 1.174.189 | 27,3 s | 118 MB | 282 MB | 367 µs | 1.461 µs |
| 2.349.682 | 56,6 s | 218 MB | 539 MB | 657 µs | 2.922 µs |

![Scalabilità](../results/eval/e5_scalability.png)

Con dati 10 volte più grandi l'indice cresce di 8 volte e la latenza media di 4,9, per via dei costi fissi. La coda (p95) cresce di 7,4 volte: i token frequenti seguono la dimensione della collezione. La costruzione include la lettura completa del file di origine anche per i campioni.

### E6. Confronto tra algoritmi

- **Obiettivo:** quantificare il vantaggio dell'indice e il costo di leggere sempre tutte le posting list.
- **Setup:** le 1.000 query di E4, k ∈ {1, 10, 100}. `BooleanQuery` esprime la stessa ricerca con il motore di Lucene, che può saltare i documenti incapaci di entrare nei primi k. La brute force è misurata una volta su 100 query.
- **Metrica:** latenza per query.

| Algoritmo (k = 10) | p50 | Media | p95 | p99 |
|---|---|---|---|---|
| MergeList | 203 µs | 599 µs | 2.952 µs | 3.825 µs |
| BooleanQuery | 168 µs | 627 µs | 2.879 µs | 8.135 µs |
| Brute force | 1.294 ms | 2.378 ms | 6.644 ms | 9.413 ms |

In media i due metodi con indice sono simili, ma la media nasconde comportamenti opposti:

| Posting della query | Query | MergeList (mediana) | BooleanQuery (mediana) | Query in cui vince BooleanQuery |
|---|---|---|---|---|
| < 1.000 | 376 | **53 µs** | 103 µs | 0 |
| 1.000 - 10.000 | 265 | **150 µs** | 317 µs | 17 |
| 10.000 - 100.000 | 157 | 317 µs | **162 µs** | 92 |
| > 100.000 | 202 | 2.140 µs | **165 µs** | 179 |

![Confronto](../results/eval/e6_comparison.png)

Leggere tutto conviene finché le liste sono corte, perché non si paga la gestione dei salti. Con liste lunghe saltare è decisivo. È la risposta sperimentale alla domanda delle slide: «È sempre conveniente leggere l'intera posting list?». No.

Per MergeList k conta poco (da 195 µs con k = 1 a 315 µs con k = 100): le liste si leggono comunque tutte.

## 7. Limiti

- **La ground truth copre solo colonne ricche di link.** Per le altre c'è solo il controllo manuale, su pochi casi.
- **La soglia del 50% misura quanto Y copre Q**, non se il join sia utile: due tabelle identiche risultano ottime ma non aggiungono nulla.
- **La pulizia può unire valori diversi.** L'effetto è positivo sulle colonne con link; sulle altre non è misurato.
- **I tempi valgono per questa macchina**, con indice in cache e un solo thread.
- **La brute force è una versione semplice in Java.** Il rapporto di circa 10.000 volte (mediana dei rapporti per query: 11.700) vale rispetto a questa. Il suo tempo varia molto tra un'esecuzione e l'altra (mediana tra 0,6 e 1,3 s nelle nostre prove), perché dipende dalla lettura da disco: il rapporto va letto come ordine di grandezza.

## 8. Conclusioni e sviluppi

L'overlap è un buon *primo filtro*: esatto, veloce e utile quando i valori identificano entità. Da solo non distingue un join da una coincidenza. Gli sviluppi più promettenti, in ordine di rapporto tra beneficio e costo:

1. **Riordinare i candidati con un confronto approssimato**, per riconoscere le entità scritte in modo diverso. In una prova preliminare su tre campioni, non inclusa nel sistema e fatta prima di aggiungere la rimozione del testo nascosto, unire i primi 100 candidati di Custom e `StandardAnalyzer` e confrontare i valori per parole in comune aumenta CR@10 di 2-4 punti e CR@20 di 4-6 punti. Serve però un secondo indice, molto più costoso da interrogare.
2. **Scegliere l'algoritmo in base alla query.** La somma delle lunghezze delle liste è nota prima di leggerle: sopra circa 100.000 posting conviene un metodo che salta, come ProbeSet.
3. **Filtrare per tipo semantico** dopo la ricerca, come DesJoin, per scartare punteggi e date.

## Riferimenti

- E. Zhu, D. Deng, F. Nargesian, R. J. Miller. *JOSIE: Overlap Set Similarity Search for Finding Joinable Tables in Data Lakes*. SIGMOD 2019.
- *DesJoin: Table-Oriented Semantic Join Discovery with LLM-Based Descriptions*. Preprint, 2025.
- P. Merialdo. *Source Discovery*, slide del corso di Ingegneria dei Dati.
