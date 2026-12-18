"""Riassume gli esperimenti E2-E6: stampa le tabelle della relazione e genera i grafici.

Uso: python scripts/plot_eval.py [cartella dei CSV, default results/eval]
"""
import csv
import math
import random
import statistics
import sys
from pathlib import Path

import matplotlib.pyplot as plt
import numpy as np
from matplotlib.ticker import FuncFormatter

from plot_stats import BLUE, INK, MUTED, compact, figure, number, save

ORANGE = "#f47230"
SYSTEM, LIGHT = "ANALYZER_CLEAN", "STANDARD"
# ANALYZER_LIGHT non compare: è la pulizia leggera riscritta con Lucene, con risultati praticamente identici
# (solo la normalizzazione NFKC manca). Il confronto è nella relazione, sezione E3.
VARIANTS = {"RAW": "Testo grezzo", "WITH_PLACEHOLDERS": "Leggera + segnaposto", LIGHT: "Pulizia leggera",
            "NO_SPANS": "Leggera − repliche colspan", "NO_ICONS": "Leggera − icone",
            "ANALYZER_DEEP": "Custom con parentesi", "ANALYZER_DEEP_NO_NOTES": "Custom − parentesi",
            SYSTEM: "Custom − nascosto (sistema)",
            "ANALYZER_WORDS": "StandardAnalyzer"}
BANDS = [(0, 1e3, "<1 K"), (1e3, 1e4, "1-10 K"), (1e4, 1e5, "10-100 K"), (1e5, math.inf, ">100 K")]


def load(path):
    with open(path, encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def percentile(values, q):
    """Nearest-rank."""
    values = sorted(values)
    return values[max(0, math.ceil(q * len(values)) - 1)]


def mean(rows, field):
    return statistics.mean(float(r[field]) for r in rows)


def effectiveness(folder):
    rows = load(folder / "e2_e3_effectiveness.csv")

    def select(variant, threshold, sample="main"):
        return [r for r in rows if r["variant"] == variant and r["threshold"] == threshold
                and r["sample"] == sample]

    def capped(answered, k):
        """Capped Recall@k: rilevanti nei primi k / min(k, rilevanti esistenti). Il massimo è sempre 1."""
        return statistics.mean(float(r[f"p{k}"]) * k / min(k, int(r["relevant"])) for r in answered)

    print("\nE2: efficacia del sistema, query con almeno un rilevante")
    print("campione soglia  query  P@1    CR@5   CR@10  CR@20  MAP@20 |  P@10   R@20  (massimi possibili)")
    for sample in ("main", "check"):
        for t in ("0.3", "0.5", "0.8"):
            a = [r for r in select(SYSTEM, t, sample) if int(r["relevant"])]
            best = statistics.mean(min(10, int(r["relevant"])) / 10 for r in a)
            recall = statistics.mean(min(20, int(r["relevant"])) / int(r["relevant"]) for r in a)
            main_metrics = [mean(a, "p1"), capped(a, 5), capped(a, 10), capped(a, 20), mean(a, "ap20")]
            print(f"{sample:8} {t}     {len(a):5}  " + "  ".join(f"{v:.3f}" for v in main_metrics)
                  + f"  |  {mean(a, 'p10'):.3f}  {mean(a, 'r20'):.3f}  ({best:.3f}, {recall:.3f})")

    cutoffs = [1, 5, 10, 20]
    fig, ax = figure("E2 · Quanto trova il sistema, rispetto a quanto si poteva trovare",
                     f"Capped Recall@k su {len([r for r in select(SYSTEM, '0.5') if int(r['relevant'])])} query "
                     "con almeno una colonna rilevante (≥ 50% delle entità in comune)")
    ax.axhline(1, color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)), label="Massimo possibile")
    for variant, color, label, offset in ((SYSTEM, BLUE, "CustomAnalyzer (sistema)", 10),
                                          (LIGHT, ORANGE, "Pulizia leggera", -20)):
        a = [r for r in select(variant, "0.5") if int(r["relevant"])]
        values = [capped(a, k) for k in cutoffs]
        ax.plot(cutoffs, values, color=color, linewidth=2, marker="o", markersize=8, label=label)
        for k, v in zip(cutoffs, values):
            ax.annotate(number(v, 2), (k, v), xytext=(0, offset), textcoords="offset points", ha="center")
    ax.set_xticks(cutoffs)
    ax.set(ylim=(0, 1.08), xlabel="k", ylabel="Capped Recall@k media")
    ax.yaxis.set_major_formatter(FuncFormatter(lambda v, _: number(v, 1)))
    ax.grid(axis="x", visible=False)
    ax.legend(frameon=False, loc="lower right")
    save(fig, folder, "e2_effectiveness.png")

    print("\nE3: ablazione (soglia 0.5), differenza rispetto alla pulizia leggera con intervallo al 95%")
    effects = {}
    for sample in ("main", "check"):
        rng = random.Random(1)
        base = {r["query"]: r for r in select(LIGHT, "0.5", sample)}
        queries = [q for q, r in base.items() if int(r["relevant"])]
        base_postings = mean(base.values(), "postings_read")
        for variant, label in VARIANTS.items():
            own = {r["query"]: r for r in select(variant, "0.5", sample)}
            delta = [float(own[q]["ap20"]) - float(base[q]["ap20"]) for q in queries]
            resampled = sorted(statistics.mean(rng.choices(delta, k=len(delta))) for _ in range(2000))
            postings = mean(own.values(), "postings_read")
            answered = [own[q] for q in queries]
            print(f"{sample:5} {label:28} P@1 {mean(answered, 'p1'):.3f}  CR@10 {capped(answered, 10):.3f}  "
                  f"CR@20 {capped(answered, 20):.3f}  MAP@20 {mean(answered, 'ap20'):.3f}  "
                  f"dMAP {statistics.mean(delta):+.4f} [{resampled[50]:+.4f}, {resampled[1949]:+.4f}]  "
                  f"posting {postings:.0f} ({100 * (postings / base_postings - 1):+.1f}%)")
            effects[sample, variant] = (statistics.mean(delta), resampled[50], resampled[1949], postings)

    names = list(reversed(VARIANTS))
    fig, axes = plt.subplots(1, 2, figsize=(10, 4.6), layout="constrained", sharey=True)
    fig.suptitle("E3 · Effetto della preparazione dei valori", x=0.01, ha="left", fontsize=14, fontweight="bold")
    for sample, color, shift, label in (("main", BLUE, 0.14, "Query di E2"), ("check", ORANGE, -0.14, "Query nuove")):
        for i, variant in enumerate(names):
            d, low, high, _ = effects[sample, variant]
            axes[0].plot([low, high], [i + shift] * 2, color=color, linewidth=2)
            axes[0].plot(d, i + shift, "o", color=color, markersize=7, label=label if i == 0 else None)
    axes[0].axvline(0, color=MUTED, linewidth=1)
    axes[0].set_title("Differenza di MAP@20 dalla pulizia leggera (95%)", loc="left", fontsize=10.5, color=MUTED)
    axes[0].set_yticks(range(len(names)), [VARIANTS[v] for v in names])
    axes[0].margins(y=0.08)
    axes[0].xaxis.set_major_formatter(FuncFormatter(lambda v, _: number(v, 2)))
    axes[0].legend(frameon=False, loc="upper right")
    for i, variant in enumerate(names):
        postings = effects["main", variant][3]
        axes[1].plot(postings, i, "o", color=BLUE, markersize=8)
        axes[1].annotate(compact(float(f"{postings:.2g}")), (postings, i), xytext=(8, 0), textcoords="offset points", va="center")
    axes[1].set_xscale("log")
    axes[1].set_xlim(3e3, 2e6)
    axes[1].set_title("Posting letti per query di E2 (media, scala logaritmica)", loc="left", fontsize=10.5, color=MUTED)
    axes[1].xaxis.set_major_formatter(FuncFormatter(lambda v, _: compact(v)))
    for ax in axes:
        ax.grid(axis="y", visible=False)
        ax.tick_params(length=0)
        ax.tick_params(axis="y", labelcolor=INK)
        for side in ("top", "right", "left"):
            ax.spines[side].set_visible(False)
    save(fig, folder, "e3_ablation.png")


def efficiency(folder):
    rows = load(folder / "e4_e6_latency.csv")

    def select(algorithm, k=None):
        return [r for r in rows if r["algorithm"] == algorithm and (k is None or r["k"] == str(k))]

    merge = select("MergeList", 10)
    x = [int(r["postings_read"]) for r in merge]
    y = [float(r["latency_us"]) for r in merge]
    slope, intercept = statistics.linear_regression(x, y)
    r2 = statistics.correlation(x, y) ** 2
    r2_size = statistics.correlation([int(r["query_size"]) for r in merge], y) ** 2
    print("\nE4: MergeList, k=10")
    print(f"latenza = {intercept:.0f} us + {1000 * slope:.2f} ns per posting, R2 {r2:.3f}; R2 rispetto a |Q| {r2_size:.3f}")
    few = [r for r in merge if int(r["postings_read"]) < 10_000]
    latency = [float(r["latency_us"]) for r in few]
    print(f"sotto 10 K posting ({len(few)} query): R2 rispetto ai posting "
          f"{statistics.correlation([int(r['postings_read']) for r in few], latency) ** 2:.3f}, "
          f"rispetto a |Q| {statistics.correlation([int(r['query_size']) for r in few], latency) ** 2:.3f}")
    features = np.column_stack([np.ones(len(x)), x, [int(r["query_size"]) for r in merge]])
    coefficients, residual, *_ = np.linalg.lstsq(features, np.array(y), rcond=None)
    print(f"modello a due termini: {coefficients[0]:.0f} us + {1000 * coefficients[1]:.2f} ns per posting "
          f"+ {coefficients[2]:.2f} us per token, R2 {1 - residual[0] / ((np.array(y) - np.mean(y)) ** 2).sum():.3f}")
    print("fascia     p50 us    p95 us    p99 us   posting mediani")
    for stratum in dict.fromkeys(r["stratum"] for r in merge):
        a = [r for r in merge if r["stratum"] == stratum]
        latency = [float(r["latency_us"]) for r in a]
        print(f"{stratum:8}" + "".join(f"{percentile(latency, q):10.0f}" for q in (0.5, 0.95, 0.99))
              + f"{statistics.median(int(r['postings_read']) for r in a):12.0f}")

    fig, ax = figure("E4 · La latenza segue i posting letti",
                     f"1.000 query, k = 10. Retta: {number(intercept)} µs + {number(1000 * slope, 1)} ns per posting, "
                     f"R² = {number(r2, 2)}")
    ax.scatter(x, y, s=16, color=BLUE, alpha=0.45, linewidths=0)
    line = [10 ** (i / 20) for i in range(0, int(20 * math.log10(max(x))) + 2)]
    ax.plot(line, [intercept + slope * v for v in line], color=MUTED, linewidth=1.5, linestyle=(0, (6, 4)))
    ax.set(xscale="log", yscale="log", xlabel="Posting letti", ylabel="Latenza (µs)")
    for axis in (ax.xaxis, ax.yaxis):
        axis.set_major_formatter(FuncFormatter(compact))
    save(fig, folder, "e4_cost.png")

    print("\nE6: confronto, latenza in us")
    for algorithm in ("MergeList", "BooleanQuery", "BruteForce"):
        for k in (1, 10, 100):
            a = [float(r["latency_us"]) for r in select(algorithm, k)]
            if a:
                print(f"{algorithm:13} k={k:<4} n={len(a):<5} p50 {percentile(a, 0.5):9.0f}  media {statistics.mean(a):9.0f}"
                      f"  p95 {percentile(a, 0.95):9.0f}  p99 {percentile(a, 0.99):9.0f}")
    boolean = {r["query_id"]: float(r["latency_us"]) for r in select("BooleanQuery", 10)}
    ours = {r["query_id"]: float(r["latency_us"]) for r in merge}
    brute = {r["query_id"]: float(r["latency_us"]) for r in select("BruteForce")}
    print(f"speedup mediano su BruteForce: {statistics.median(brute[q] / ours[q] for q in brute):.0f}x")
    series = {"MergeList": [], "BooleanQuery": []}
    labels = []
    for low, high, label in BANDS:
        ids = [r["query_id"] for r in merge if low <= int(r["postings_read"]) < high]
        series["MergeList"].append(statistics.median(ours[q] for q in ids))
        series["BooleanQuery"].append(statistics.median(boolean[q] for q in ids))
        labels.append(f"{label}\n({len(ids)} query)")
        print(f"posting {label:9} n={len(ids):<4} MergeList {series['MergeList'][-1]:7.0f}  "
              f"BooleanQuery {series['BooleanQuery'][-1]:7.0f}  BooleanQuery vince {sum(boolean[q] < ours[q] for q in ids)}")
    fig, ax = figure("E6 · MergeList e BooleanQuery hanno punti di forza opposti",
                     "Latenza mediana per numero di posting dei token della query, k = 10, scala logaritmica")
    for (name, values), color in zip(series.items(), (BLUE, ORANGE)):
        ax.plot(range(len(BANDS)), values, color=color, linewidth=2, marker="o", markersize=8, label=name)
        for i, v in enumerate(values):
            above = v == max(series["MergeList"][i], series["BooleanQuery"][i])
            ax.annotate(number(v), (i, v), xytext=(0, 9 if above else -17), textcoords="offset points", ha="center")
    ax.set_xticks(range(len(BANDS)), labels)
    ax.set(yscale="log", ylim=(30, 6000), xlabel="Posting delle liste della query", ylabel="Latenza mediana (µs)")
    ax.yaxis.set_major_formatter(FuncFormatter(compact))
    ax.grid(axis="x", visible=False)
    ax.legend(frameon=False, loc="upper left")
    save(fig, folder, "e6_comparison.png")


def scalability(folder):
    rows = load(folder / "e5_scalability.csv")
    print("\nE5: scalabilità")
    for r in rows:
        print("  ".join(f"{k}={v}" for k, v in r.items()))
    x = [int(r["columns"]) / 1e6 for r in rows]
    fig, axes = plt.subplots(1, 3, figsize=(11, 3.6), layout="constrained")
    fig.suptitle("E5 · Crescita con il numero di colonne indicizzate", x=0.01, ha="left", fontsize=14, fontweight="bold")
    for ax, field, title in zip(axes, ("build_seconds", "inverted_index_mb", "latency_mean_us"),
                                ("Costruzione (s)", "Indice invertito (MB)", "Latenza media (µs)")):
        y = [float(r[field]) for r in rows]
        ax.plot(x, y, color=BLUE, linewidth=2, marker="o", markersize=8)
        ax.annotate(number(y[-1]), (x[-1], y[-1]), xytext=(-8, 4), textcoords="offset points", ha="right")
        ax.set_title(title, loc="left", fontsize=10.5, color=MUTED)
        ax.set(xlim=(0, 2.55), ylim=(0, max(y) * 1.15), xlabel="Milioni di colonne")
        ax.xaxis.set_major_formatter(FuncFormatter(lambda v, _: number(v, 1)))
        ax.yaxis.set_major_formatter(FuncFormatter(lambda v, _: number(v)))
        ax.tick_params(length=0)
        for side in ("top", "right", "left"):
            ax.spines[side].set_visible(False)
    save(fig, folder, "e5_scalability.png")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    folder = Path(sys.argv[1] if len(sys.argv) > 1 else "results/eval")
    effectiveness(folder)
    efficiency(folder)
    scalability(folder)
    print(f"\nGrafici salvati in {folder}")


if __name__ == "__main__":
    main()
