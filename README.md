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

## Verifica di correttezza sul dataset

Confronta i top-10 di 200 query reali con il calcolo esatto senza indice (circa 90 secondi):

```powershell
.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=it.uniroma3.idd.joinsearch.eval.ExactnessExperiment"
```

## Come una tabella diventa un insieme di insiemi

- **Insieme**: i valori distinti di una colonna. **Token**: il valore intero di una cella.
- **Intestazione**: le righe iniziali composte solo da celle header. Le celle header successive sono valori.
- **Normalizzazione**: Unicode NFKC, minuscole, spazi. Punteggiatura e accenti restano.
- **Nulli**: celle vuote e segnaposto (`—`, `-`, `n/a`, `unknown`, ...), esclusi dagli insiemi.

## Problemi noti

Se Maven fallisce con `PKIX path building failed` su Windows, probabilmente un antivirus ispeziona il
traffico HTTPS. Si può far usare a Java i certificati di Windows, senza disattivare le verifiche:

```powershell
$env:MAVEN_OPTS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
```
