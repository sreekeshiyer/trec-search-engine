#!/usr/bin/env python3
"""Evaluate TREC run files and print a league table.

Every run file in --runs is scored with the official trec_eval program.
The "all" (averaged over queries) value of each measure is collected,
then the runs are sorted by MAP and written to a CSV file.

If trec_eval is not installed (for example on Windows, where it needs a C compiler),
a built-in scorer computes the same measures the same way, so the pipeline still runs.
Official numbers for the report and the league table should come from real trec_eval.

Examples (from the repo root):
    python3 scripts/evaluate.py --qrels data/cranfield-sample/qrels.txt --runs results/cranfield
    python3 scripts/evaluate.py --qrels data/qrels1.txt --runs results/trec --per-query
"""

import argparse
import csv
import os
import shutil
import subprocess
import sys
from pathlib import Path

# trec_eval options -> the measure names it prints
TREC_EVAL_MEASURES = ["-m", "map", "-m", "P.5,10", "-m", "recall.100,1000",
                      "-m", "recip_rank", "-m", "num_rel_ret", "-m", "num_q"]
COLUMNS = ["map", "P_5", "P_10", "recall_100", "recall_1000", "recip_rank", "num_rel_ret", "num_q"]


# The team .gitignore keeps a local trec_eval build in <repo>/trec_eval/
REPO_DIR = Path(__file__).resolve().parent.parent / "trec_eval"


def find_trec_eval(given):
    """--trec-eval if given, else $TREC_EVAL, else <repo>/trec_eval/, else the PATH. None if not found."""
    if given:
        if not Path(given).is_file():
            sys.exit(f"Error: trec_eval not found at {given}")
        return given
    candidates = [os.environ.get("TREC_EVAL"),
                  str(REPO_DIR / "trec_eval"), str(REPO_DIR / "trec_eval.exe"),
                  shutil.which("trec_eval")]
    for c in candidates:
        if c and Path(c).is_file() and os.access(c, os.X_OK):
            return c
    return None


def run_trec_eval(trec_eval, qrels, run_file, extra_args=()):
    """Run trec_eval and return its stdout, or exit with its error message."""
    cmd = [trec_eval, *extra_args, str(qrels), str(run_file)]
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(f"Error: trec_eval failed on {run_file}:\n{result.stderr.strip()}")
    return result.stdout


def parse_summary(output):
    """Keep the 'all' rows of trec_eval output:  measure <tab> all <tab> value."""
    scores = {}
    for line in output.splitlines():
        parts = line.split()
        if len(parts) == 3 and parts[1] == "all":
            scores[parts[0]] = float(parts[2])
    return scores


def parse_per_query(output, measure="map"):
    """Keep one measure per query (rows where the query id is not 'all')."""
    rows = []
    for line in output.splitlines():
        parts = line.split()
        if len(parts) == 3 and parts[0] == measure and parts[1] != "all":
            rows.append((parts[1], float(parts[2])))
    return rows


# ---------- built-in scorer (used only when trec_eval is not available) ----------

def load_qrels(path):
    """qrels lines: query 0 docno relevance. Relevance >= 1 counts as relevant, as in trec_eval."""
    qrels = {}
    with open(path) as f:
        for line in f:
            parts = line.split()
            if len(parts) >= 4:
                qrels.setdefault(parts[0], {})[parts[2]] = int(parts[3])
    return qrels


def load_run(path):
    """Run lines: query Q0 docno rank score tag. Ranked like trec_eval: score descending,
    ties broken by docno descending (trec_eval ignores the rank column)."""
    run = {}
    with open(path) as f:
        for line in f:
            parts = line.split()
            if len(parts) >= 5:
                run.setdefault(parts[0], []).append((float(parts[4]), parts[2]))
    return {q: [doc for _, doc in sorted(hits, reverse=True)] for q, hits in run.items()}


def score_query(ranked, judged):
    relevant = {doc for doc, rel in judged.items() if rel >= 1}
    num_rel = len(relevant)
    found, ap, rr = 0, 0.0, 0.0
    found_at = {}
    for i, doc in enumerate(ranked, start=1):
        if doc in relevant:
            found += 1
            ap += found / i
            if rr == 0.0:
                rr = 1.0 / i
        if i in (5, 10, 100, 1000):
            found_at[i] = found
    at = lambda k: found_at.get(k, found)  # fewer than k results: all of them count
    return {
        "map": ap / num_rel if num_rel else 0.0,
        "P_5": at(5) / 5, "P_10": at(10) / 10,
        "recall_100": at(100) / num_rel if num_rel else 0.0,
        "recall_1000": at(1000) / num_rel if num_rel else 0.0,
        "recip_rank": rr,
        "num_rel_ret": found,
    }


def builtin_scores(qrels, run_file):
    """Per-query scores for queries that appear in both the run and the qrels (as trec_eval does)."""
    run = load_run(run_file)
    return {q: score_query(ranked, qrels[q]) for q, ranked in run.items() if q in qrels}


def builtin_summary(per_query):
    n = len(per_query)
    if n == 0:
        sys.exit("Error: no query in the run file appears in the qrels (check the query ids)")
    summary = {c: sum(s[c] for s in per_query.values()) / n
               for c in ("map", "P_5", "P_10", "recall_100", "recall_1000", "recip_rank")}
    summary["num_rel_ret"] = sum(s["num_rel_ret"] for s in per_query.values())
    summary["num_q"] = n
    return summary


def collect_runs(runs_arg):
    path = Path(runs_arg)
    if path.is_dir():
        files = sorted(p for p in path.iterdir() if p.is_file() and p.suffix == ".txt")
    else:
        files = [path]
    if not files:
        sys.exit(f"Error: no .txt run files found in {runs_arg}")
    return files


def fmt(value, column):
    if column in ("num_rel_ret", "num_q"):
        return str(int(value))
    return f"{value:.4f}"


def main():
    ap = argparse.ArgumentParser(description="Score TREC run files and rank them by MAP.")
    ap.add_argument("--qrels", required=True, help="relevance judgements in TREC qrels format")
    ap.add_argument("--runs", default="results", help="a run file, or a folder of .txt run files")
    ap.add_argument("--trec-eval", dest="trec_eval", help="path to the trec_eval program")
    ap.add_argument("--out", default="results/league_table.csv", help="CSV file for the league table")
    ap.add_argument("--per-query", action="store_true",
                    help="also write per-query MAP for each run (for significance tests)")
    args = ap.parse_args()

    trec_eval = find_trec_eval(args.trec_eval)
    qrels = Path(args.qrels)
    if not qrels.is_file():
        sys.exit(f"Error: qrels file not found: {qrels}")
    if trec_eval:
        print(f"Scoring with trec_eval: {trec_eval}\n")
    else:
        print("trec_eval not found: using the built-in scorer (same measures). "
              "Use real trec_eval for official numbers.\n")
        qrels_data = load_qrels(qrels)

    Path(args.out).parent.mkdir(parents=True, exist_ok=True)

    table = []
    for run_file in collect_runs(args.runs):
        if trec_eval:
            scores = parse_summary(run_trec_eval(trec_eval, qrels, run_file, TREC_EVAL_MEASURES))
            missing = [c for c in COLUMNS if c not in scores]
            if missing:
                sys.exit(f"Error: trec_eval output for {run_file} is missing {', '.join(missing)}")
        else:
            per_query_scores = builtin_scores(qrels_data, run_file)
            scores = builtin_summary(per_query_scores)
        table.append((run_file.stem, scores))

        if args.per_query:
            if trec_eval:
                per_query = parse_per_query(run_trec_eval(trec_eval, qrels, run_file, ["-q", "-m", "map"]))
            else:
                per_query = [(q, round(s["map"], 4)) for q, s in per_query_scores.items()]
            pq_file = Path(args.out).with_name(f"per_query_{run_file.stem}.csv")
            with open(pq_file, "w", newline="") as f:
                writer = csv.writer(f)
                writer.writerow(["query", "ap"])
                writer.writerows(per_query)

    table.sort(key=lambda row: row[1]["map"], reverse=True)

    with open(args.out, "w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["rank", "run", *COLUMNS])
        for rank, (name, scores) in enumerate(table, start=1):
            writer.writerow([rank, name, *(fmt(scores[c], c) for c in COLUMNS)])

    name_width = max(len("run"), *(len(name) for name, _ in table))
    header = f"{'#':>3}  {'run':<{name_width}}  " + "  ".join(f"{c:>11}" for c in COLUMNS)
    print(header)
    print("-" * len(header))
    for rank, (name, scores) in enumerate(table, start=1):
        print(f"{rank:>3}  {name:<{name_width}}  " + "  ".join(f"{fmt(scores[c], c):>11}" for c in COLUMNS))
    print(f"\nLeague table written to {args.out}")


if __name__ == "__main__":
    main()
