"""Genera i grafici del dataset a partire dai CSV prodotti da DatasetStats.

Uso: python scripts/plot_stats.py [cartella dei CSV, default results/stats]
"""
import csv
import sys
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.ticker import FuncFormatter

BLUE, INK, MUTED, GRID = "#257de0", "#191919", "#666666", "#e6e6e6"

plt.rcParams.update({
    "font.family": ["Segoe UI", "Arial", "DejaVu Sans"], "font.size": 11,
    "axes.edgecolor": GRID, "axes.labelcolor": MUTED, "text.color": INK,
    "xtick.color": MUTED, "ytick.color": MUTED, "axes.grid": True, "axes.axisbelow": True,
    "grid.color": GRID, "grid.linewidth": 0.8, "figure.facecolor": "white",
})


def number(v, decimals=0):
    """Formato italiano: 1.234,5"""
    return f"{v:,.{decimals}f}".translate(str.maketrans(",.", ".,"))


def compact(v, _=None):
    if v >= 1e6:
        return f"{v / 1e6:g}".replace(".", ",") + " M"
    return f"{v / 1e3:g}".replace(".", ",") + " K" if v >= 1e3 else f"{v:g}"


def read(folder, name):
    with open(folder / name, encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f))[1:]
    return [(r[0], float(r[1])) for r in rows]


def figure(title, subtitle, size=(9, 4.6)):
    fig, ax = plt.subplots(figsize=size, layout="constrained")
    ax.set_title(f"{title}\n", loc="left", fontsize=14, fontweight="bold")
    ax.annotate(subtitle, (0, 1), xycoords="axes fraction", xytext=(0, 9), textcoords="offset points",
                color=MUTED, fontsize=10.5)
    for side in ("top", "right", "left"):
        ax.spines[side].set_visible(False)
    ax.tick_params(length=0)
    return fig, ax


def save(fig, folder, name):
    fig.savefig(folder / name, dpi=200)
    plt.close(fig)


def distribution(folder, source, output, title, subtitle, xlabel, ylabel, last, first=0):
    """Una barra per valore esatto; l'ultima raccoglie tutta la coda, così nulla è nascosto."""
    data = {int(v): c for v, c in read(folder, source)}
    heights = [data.get(v, 0) for v in range(first, last + 1)]
    heights.append(sum(c for v, c in data.items() if v > last))
    labels = [str(v) for v in range(first, last + 1)] + [f">{last}"]
    fig, ax = figure(title, subtitle)
    ax.bar(range(len(heights)), heights, width=0.78, color=BLUE)
    step = 1 if len(labels) <= 22 else 5
    ticks = [i for i in range(len(labels) - 1) if (i + first) % step == 0]
    if len(labels) - 1 - ticks[-1] < step / 2:
        ticks.pop()
    ticks.append(len(labels) - 1)
    ax.set_xticks(ticks, [labels[i] for i in ticks])
    ax.grid(axis="x", visible=False)
    ax.yaxis.set_major_formatter(FuncFormatter(compact))
    ax.set_xlabel(xlabel)
    ax.set_ylabel(ylabel)
    total = sum(heights)
    for i in {max(range(len(heights)), key=heights.__getitem__), len(heights) - 1}:
        share = number(100 * heights[i] / total, 1) + "%"
        ax.annotate(share, (i, heights[i]), xytext=(0, 4), textcoords="offset points",
                    ha="center", color=INK, fontsize=10)
    ax.margins(x=0.01, y=0.1)
    save(fig, folder, output)


def horizontal(folder, rows, output, title, subtitle, xlabel):
    fig, ax = figure(title, subtitle, (9, 1.6 + 0.3 * len(rows)))
    rows = rows[::-1]
    ax.barh([r[0] for r in rows], [r[1] for r in rows], height=0.66, color=BLUE)
    for i, (_, v) in enumerate(rows):
        ax.annotate(number(v), (v, i), xytext=(5, 0), textcoords="offset points", va="center", fontsize=10)
    ax.tick_params(axis="y", labelcolor=INK)
    ax.grid(axis="y", visible=False)
    ax.xaxis.set_major_formatter(FuncFormatter(compact))
    ax.set_xlabel(xlabel)
    ax.margins(x=0.12, y=0.02)
    save(fig, folder, output)


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    folder = Path(sys.argv[1] if len(sys.argv) > 1 else "results/stats")
    with open(folder / "summary.csv", encoding="utf-8", newline="") as f:
        s = {r["metric"]: float(r["value"]) for r in csv.DictReader(f)}

    def describe(name):
        return (f"Media {number(s[name + '_mean'], 1)} · mediana {number(s[name + '_p50'])} · "
                f"p95 {number(s[name + '_p95'])} · massimo {number(s[name + '_max'])}")

    tables = f"{number(s['tables'])} tabelle"
    distribution(folder, "rows_per_table.csv", "01_rows.png", "Righe per tabella",
                 f"{tables}, intestazione inclusa. {describe('rows_per_table')}",
                 "Numero di righe", "Tabelle", 50, 1)
    distribution(folder, "columns_per_table.csv", "02_columns.png", "Colonne per tabella",
                 f"{tables}. {describe('columns_per_table')}", "Numero di colonne", "Tabelle", 20, 1)
    distribution(folder, "distinct_per_column.csv", "03_distinct.png", "Valori distinti per colonna",
                 f"{number(s['columns'])} colonne, valori normalizzati non nulli. {describe('distinct_per_column')}",
                 "Valori distinti, cioè |X|", "Colonne", 50)
    distribution(folder, "nulls_per_table.csv", "04_nulls.png", "Valori nulli per tabella",
                 f"Celle vuote e segnaposto. {describe('nulls_per_table')}",
                 "Numero di valori nulli", "Tabelle", 40)

    freq = [(int(v), c) for v, c in read(folder, "token_frequency.csv")]
    fig, ax = figure("Lunghezza delle posting list",
                     f"{number(s['distinct_tokens'])} token distinti: "
                     f"il {number(100 * s['singleton_token_ratio'], 1)}% compare in una sola colonna")
    ax.scatter([v for v, _ in freq], [c for _, c in freq], s=14, color=BLUE, alpha=0.6, linewidths=0)
    ax.set(xscale="log", yscale="log", xlabel="Lunghezza della posting list (colonne che contengono il token)",
           ylabel="Numero di token")
    longest = read(folder, "top_tokens.csv")[0]
    ax.annotate(f"“{longest[0]}”: {number(longest[1])} colonne", (longest[1], 1), xytext=(0, 12),
                textcoords="offset points", ha="right")
    save(fig, folder, "05_posting_lists.png")

    horizontal(folder, read(folder, "top_tokens.csv")[:15], "06_top_tokens.png", "I 15 token più frequenti",
               "Sono le posting list più costose da leggere per MergeList", "Colonne che contengono il token")

    types = sorted(read(folder, "cell_types.csv"), key=lambda r: -r[1])
    horizontal(folder, types, "07_cell_types.png", "Celle per tipo",
               f"{number(sum(c for _, c in types))} celle, tipo dichiarato nel dataset", "Celle")

    print(f"Grafici salvati in {folder}")


if __name__ == "__main__":
    main()
