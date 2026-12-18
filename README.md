# Joinable Table Search con MergeList

Homework 5 di Ingegneria dei Dati, Università Roma Tre. Data una colonna, il sistema cerca le k colonne
con il maggior numero di valori in comune (*top-k overlap set similarity search*), con l'algoritmo
MergeList su Apache Lucene.

## Requisiti

- JDK 21 o successivo, con `JAVA_HOME` impostata. Maven non serve: c'è il wrapper (`mvnw`).
- Python 3.10 o successivo, solo per i grafici.
- Il file `tables.json` del dataset [Mentor](https://gitlab.com/Rm3UofA/Mentor/Datasets), estratto in `data/`.
  La cartella `data/` è esclusa da Git: ognuno deve scaricare il dataset in locale.

## Statistiche del dataset

I comandi sono per PowerShell; su Linux e macOS usare `./mvnw` e `.venv/bin/python`.

```powershell
.\mvnw.cmd test
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=it.uniroma3.idd.joinsearch.stats.DatasetStats"
```

L'analisi legge tutto il file e produce:

- `results/stats/*.csv`: `summary.csv` e le distribuzioni complete;
- `data/derived/tables.bin`: tabelle in formato compatto (circa 1,5 GB), usate dalle fasi successive.

Per i grafici:

```powershell
python -m venv .venv
.\.venv\Scripts\python -m pip install -r scripts\requirements.txt
.\.venv\Scripts\python scripts\plot_stats.py
```

## Indice e ricerca

Dopo le statistiche (che creano `data/derived/tables.bin`), si costruisce l'indice Lucene in `data/index`:

```powershell
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=it.uniroma3.idd.joinsearch.SearchCli" "-Dexec.args=index"
```

Sessione interattiva di ricerca (`help` elenca i comandi, `exit` esce):

```powershell
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=it.uniroma3.idd.joinsearch.SearchCli" "-Dexec.args=search"
```

```text
page Serie_A
outside Serie_A#2.1_2#0
values Roma; Milano; Torino; Napoli; La Spezia; Firenze
```

Un `columnId` ha la forma `Pagina#tabella#colonna`. La prima ricerca è più lenta delle successive: la JVM
e la cache del disco sono fredde.

## Esperimenti

Risultati e grafici sono in `results/eval`; obiettivi, metriche e discussione in
[docs/relazione.md](docs/relazione.md). Per la presentazione: [docs/presentazione.md](docs/presentazione.md).

| Esperimento | Classe in `it.uniroma3.idd.joinsearch.eval` | Durata indicativa |
|---|---|---|
| E1 correttezza sul dataset | `ExactnessExperiment` | 4 min |
| E2 efficacia, E3 ablazione | `EffectivenessExperiment` | 20 min |
| E2 coppie per il controllo manuale | `JudgmentSheet` | 1 min |
| E4 costo, E6 confronto | `LatencyExperiment` | 10 min |
| E5 scalabilità | `ScalabilityExperiment` | 5 min |

Vanno eseguiti uno alla volta, a computer scarico, sostituendo il nome della classe:

```powershell
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=it.uniroma3.idd.joinsearch.eval.ExactnessExperiment"
```

Tabelle riassuntive e grafici:

```powershell
.\.venv\Scripts\python scripts\plot_eval.py
```

Il controllo manuale di E2 parte da `results/eval/manual_sheet.csv`, prodotto da `JudgmentSheet`:

- `revisione_giudizi.xlsx`: il foglio compilato dal gruppo. "Istruzioni" spiega il criterio, "Giudizi" contiene le
  54 coppie con il giudizio e le note, "Confronto" li confronta con quelli proposti da Claude;
- `manual_judgments.csv`: i giudizi finali, usati nella relazione;
- `manual_entity_labels.csv`: le etichette automatiche delle stesse coppie, da aprire solo dopo aver giudicato.

Gli indici degli esperimenti occupano circa 6 GB in `data/eval-indexes`; si possono cancellare alla fine.

## Come una tabella diventa un insieme di insiemi

- **Insieme**: i valori distinti di una colonna. **Token**: il valore intero di una cella.
- **Intestazione**: le righe iniziali composte solo da celle header. Le celle header successive sono valori.
- **Pulizia**: un `CustomAnalyzer` di Lucene (`CellAnalyzers.CLEAN`) uniforma minuscole e spazi e toglie residui di
  icone, testo nascosto di Wikipedia (chiavi di ordinamento come `Czerniak, KonradKonrad Czerniak`, nomi di file come
  `File:Dagger-14-plain.png`), parentesi, accenti e punteggiatura. I valori senza lettere, come i punteggi, non
  perdono la punteggiatura.
- **Nulli**: celle vuote e segnaposto (`—`, `-`, `n/a`, `unknown`, ...), esclusi dagli insiemi.

## Problemi noti

Se Maven fallisce con `PKIX path building failed` su Windows, probabilmente un antivirus ispeziona il
traffico HTTPS. Si può far usare a Java i certificati di Windows, senza disattivare le verifiche:

```powershell
$env:MAVEN_OPTS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
```
