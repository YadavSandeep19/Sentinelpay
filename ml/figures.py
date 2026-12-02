"""Builds the paper figures from the tables in ml/results/.

Usage (from the repo root):
  python ml/figures.py

Writes PNG and PDF files to ml/figures/. The style is plain grayscale with different
line styles and markers, so the figures stay readable when the paper is printed in black
and white and for readers with colour vision deficiency.
"""
import os

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
import numpy as np  # noqa: E402
import pandas as pd  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "results")
OUT = os.path.join(HERE, "figures")

COL = 3.5          # IEEE single column width in inches
GREY = "0.35"
LIGHT = "0.75"

plt.rcParams.update({
    "font.family": "serif",
    "font.size": 8,
    "axes.labelsize": 8,
    "axes.titlesize": 8,
    "legend.fontsize": 7,
    "xtick.labelsize": 7,
    "ytick.labelsize": 7,
    "axes.linewidth": 0.6,
    "axes.edgecolor": "0.3",
    "axes.grid": True,
    "grid.color": "0.88",
    "grid.linewidth": 0.5,
    "figure.dpi": 300,
    "savefig.dpi": 300,
    "savefig.bbox": "tight",
    "savefig.pad_inches": 0.02,
})

STYLE = {   # detector: (line style, marker, colour)
    "rule":    ("-", "o", "0.0"),
    "zscore":  ("--", "s", "0.45"),
    "iforest": ("-", "^", "0.0"),
    "lof":     ("--", "v", "0.45"),
    "ocsvm":   (":", "D", "0.2"),
    "forest":  ("-.", "x", "0.6"),
}
LABEL = {"rule": "Rules", "zscore": "Z-score", "iforest": "Isolation Forest",
         "lof": "LOF", "ocsvm": "One-Class SVM", "forest": "Random Forest (ref.)"}


def tidy(ax):
    ax.spines["top"].set_visible(False)
    ax.spines["right"].set_visible(False)
    ax.set_axisbelow(True)


def fig_comparison():
    """PR-AUC of every detector against the overlap level."""
    df = pd.read_csv(os.path.join(RES, "comparison_all.csv"))
    m = df.groupby(["detector", "overlap"])["pr_auc"].mean().unstack()
    sd = df.groupby(["detector", "overlap"])["pr_auc"].std(ddof=0).unstack()

    fig, ax = plt.subplots(figsize=(COL, 2.3))
    for det in ["rule", "zscore", "lof", "iforest", "ocsvm", "forest"]:
        ls, mk, c = STYLE[det]
        ax.errorbar(m.columns, m.loc[det], yerr=sd.loc[det], linestyle=ls, marker=mk,
                    color=c, markersize=3.5, linewidth=1.0, capsize=2, elinewidth=0.6,
                    label=LABEL[det])
    ax.set_xlabel("Overlap level")
    ax.set_ylabel("PR-AUC")
    ax.set_xticks([0.0, 0.5, 1.0])
    ax.set_ylim(0, 1.05)
    ax.legend(ncol=3, frameon=False, loc="upper center", bbox_to_anchor=(0.5, -0.32),
              handlelength=2.2, columnspacing=1.0, handletextpad=0.5)
    tidy(ax)
    save(fig, "fig_detector_comparison")


def fig_rq1():
    """Change in PR-AUC when one evidence category is removed (Isolation Forest)."""
    df = pd.read_csv(os.path.join(RES, "rq1_all.csv"))
    df = df[df["detector"] == "iforest"]
    m = df.groupby(["overlap", "variant"])["pr_auc"].mean()
    cats = ["authentication", "device", "behavioural", "temporal", "transactional"]
    overlaps = sorted(df["overlap"].unique())

    fig, ax = plt.subplots(figsize=(COL, 2.3))
    width = 0.26
    x = np.arange(len(cats))
    hatches = ["", "///", "..."]
    greys = ["0.25", "0.55", "0.85"]
    for i, ov in enumerate(overlaps):
        vals = [m[(ov, "minus_" + c)] - m[(ov, "full")] for c in cats]
        ax.bar(x + (i - 1) * width, vals, width * 0.92, color=greys[i], edgecolor="0.15",
               linewidth=0.5, hatch=hatches[i], label=f"overlap {ov:.1f}")
    ax.axhline(0, color="0.2", linewidth=0.6)
    ax.set_xticks(x)
    ax.set_xticklabels(["auth.", "device", "behav.", "temporal", "transact."])
    ax.set_ylabel("Change in PR-AUC when removed")
    ax.legend(frameon=False, ncol=3, loc="upper center", bbox_to_anchor=(0.5, -0.12),
              columnspacing=1.2, handletextpad=0.5)
    tidy(ax)
    save(fig, "fig_rq1_ablation")


def fig_rq2():
    """Session recall against the number of sessions an attack is spread over."""
    df = pd.read_csv(os.path.join(RES, "rq2c_all.csv"))
    m = df.groupby(["detector", "window_h", "spread"])["session_recall"].mean()
    ks = sorted(df["spread"].unique())

    fig, ax = plt.subplots(figsize=(COL, 2.3))
    for det in ["ocsvm", "iforest", "rule"]:
        ls, mk, c = STYLE[det]
        ax.plot(ks, [m[(det, 0, k)] for k in ks], linestyle="-", marker=mk, color=c,
                markersize=3.5, linewidth=1.0, label=LABEL[det] + ", single session")
        ax.plot(ks, [m[(det, 96, k)] for k in ks], linestyle="--", marker=mk, color=c,
                markersize=3.5, linewidth=1.0, markerfacecolor="white",
                label=LABEL[det] + ", 96 h window")
    ax.set_xlabel("Sessions the attack is spread over (k)")
    ax.set_ylabel("Session recall at 1% alert budget")
    ax.set_xticks(ks)
    ax.set_ylim(0, 1.05)
    ax.legend(frameon=False, ncol=2, loc="upper center", bbox_to_anchor=(0.5, -0.32),
              handlelength=2.2, labelspacing=0.3, columnspacing=0.8, handletextpad=0.5)
    tidy(ax)
    save(fig, "fig_rq2_spread")


def fig_rq3():
    """Detector rank under each false-positive definition, overlap 0.5."""
    df = pd.read_csv(os.path.join(RES, "rq3_rankings.csv"))
    df = df[df["overlap"] == 0.5]
    defs = ["fp_def1_fpr", "fp_def2_tpr_at_fpr", "fp_def3_recall_at_budget",
            "fp_def4_alert_reduction", "fp_def5_false_alert_share"]
    names = ["Standard\nFPR", "TPR at\n1% FPR", "Recall at\nbudget",
             "Alert\nreduction", "False alert\nshare"]
    dets = ["rule", "zscore", "lof", "iforest", "ocsvm"]
    grid = np.array([[df.loc[df["detector"] == d, c].iloc[0] for c in defs] for d in dets])

    fig, ax = plt.subplots(figsize=(COL, 2.0))
    ax.imshow(grid, cmap="Greys_r", vmin=0.5, vmax=5.5, aspect="auto")
    for i in range(len(dets)):
        for j in range(len(defs)):
            v = int(grid[i, j])
            ax.text(j, i, str(v), ha="center", va="center", fontsize=8,
                    color="white" if v <= 2 else "black")
    ax.set_xticks(range(len(defs)), names, fontsize=6.5)
    ax.set_yticks(range(len(dets)), [LABEL[d] for d in dets])
    ax.set_xticks(np.arange(len(defs)) - 0.5, minor=True)
    ax.set_yticks(np.arange(len(dets)) - 0.5, minor=True)
    ax.grid(which="minor", color="white", linewidth=1.2)
    ax.grid(which="major", visible=False)
    ax.tick_params(which="minor", length=0)
    save(fig, "fig_rq3_ranks")


def save(fig, name):
    os.makedirs(OUT, exist_ok=True)
    for ext in ("png", "pdf"):
        fig.savefig(os.path.join(OUT, f"{name}.{ext}"))
    plt.close(fig)
    print("wrote", os.path.join(OUT, name + ".png"))


if __name__ == "__main__":
    fig_comparison()
    fig_rq1()
    fig_rq2()
    fig_rq3()
