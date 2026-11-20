#!/usr/bin/env python3
"""Evaluate TREC run files with the official NIST trec_eval executable."""

import argparse
import csv
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

TREC_EVAL_MEASURES = [
    "-m", "map", "-m", "P.5,10", "-m", "recall.100,1000",
    "-m", "recip_rank", "-m", "num_rel_ret", "-m", "num_q",
]
COLUMNS = [
    "map", "P_5", "P_10", "recall_100", "recall_1000",
    "recip_rank", "num_rel_ret", "num_q",
]
REPO_DIR = Path(__file__).resolve().parent.parent / "trec_eval"


def find_trec_eval(given):
    """Find the official executable from the CLI, environment, repository, or PATH."""
    if given:
        if not Path(given).is_file() or not os.access(given, os.X_OK):
            sys.exit(f"Error: executable trec_eval not found at {given}")
        return given
    candidates = [
        os.environ.get("TREC_EVAL"),
        str(REPO_DIR / "trec_eval"),
        str(REPO_DIR / "trec_eval.exe"),
        shutil.which("trec_eval"),
    ]
    for candidate in candidates:
        if candidate and Path(candidate).is_file() and os.access(candidate, os.X_OK):
            return candidate
    sys.exit("Error: trec_eval not found. Build it with 'make -C trec_eval' or pass --trec-eval.")


def run_trec_eval(trec_eval, qrels, run_file, extra_args=()):
    command = [trec_eval, *extra_args, str(qrels), str(run_file)]
    result = subprocess.run(command, capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(f"Error: trec_eval failed on {run_file}:\n{result.stderr.strip()}")
    return result.stdout


def parse_summary(output):
    scores = {}
    for line in output.splitlines():
        parts = line.split()
        if len(parts) == 3 and parts[1] == "all":
            scores[parts[0]] = float(parts[2])
    return scores


def parse_per_query(output):
    rows = []
    for line in output.splitlines():
        parts = line.split()
        if len(parts) == 3 and parts[0] == "map" and parts[1] != "all":
            rows.append((parts[1], float(parts[2])))
    return rows


def normalize_docno(docno):
    """Canonicalise Federal Register IDs from qrels to the run-file form."""
    parts = docno.split()
    if len(parts) == 2 and parts[0].startswith("FR") and ":" in parts[0] and parts[0].endswith("-"):
        return parts[0].replace(":", "-", 1) + parts[1]
    return docno


def write_normalized_qrels(source, destination):
    """Write standard four-column qrels after normalising IDs containing spaces."""
    with open(source) as source_file, open(destination, "w") as destination_file:
        for line in source_file:
            parts = line.split()
            if len(parts) < 4:
                continue
            docno = normalize_docno(" ".join(parts[2:-1]))
            destination_file.write(f"{parts[0]} {parts[1]} {docno} {parts[-1]}\n")


def collect_runs(runs_arg):
    path = Path(runs_arg)
    files = sorted(path.glob("*.txt")) if path.is_dir() else [path]
    if not files:
        sys.exit(f"Error: no .txt run files found in {runs_arg}")
    return [file for file in files if file.is_file()]


def fmt(value, column):
    return str(int(value)) if column in ("num_rel_ret", "num_q") else f"{value:.4f}"


def main():
    parser = argparse.ArgumentParser(description="Score TREC run files with trec_eval.")
    parser.add_argument("--qrels", required=True, help="relevance judgements in TREC qrels format")
    parser.add_argument("--runs", default="results", help="a run file, or a folder of .txt run files")
    parser.add_argument("--trec-eval", dest="trec_eval", help="path to the trec_eval executable")
    parser.add_argument("--out", default="results/league_table.csv", help="CSV output path")
    parser.add_argument("--per-query", action="store_true", help="also write per-query MAP")
    args = parser.parse_args()

    trec_eval = find_trec_eval(args.trec_eval)
    qrels = Path(args.qrels)
    if not qrels.is_file():
        sys.exit(f"Error: qrels file not found: {qrels}")

    temporary_qrels = tempfile.NamedTemporaryFile(mode="w", suffix=".qrels", delete=False)
    temporary_qrels.close()
    try:
        write_normalized_qrels(qrels, temporary_qrels.name)
        evaluation_qrels = Path(temporary_qrels.name)
        print(f"Scoring with trec_eval: {trec_eval}\n")
        Path(args.out).parent.mkdir(parents=True, exist_ok=True)

        table = []
        for run_file in collect_runs(args.runs):
            scores = parse_summary(
                run_trec_eval(trec_eval, evaluation_qrels, run_file, TREC_EVAL_MEASURES)
            )
            missing = [column for column in COLUMNS if column not in scores]
            if missing:
                sys.exit(f"trec_eval output for {run_file} is missing {', '.join(missing)}")
            table.append((run_file.stem, scores))

            if args.per_query:
                output = run_trec_eval(trec_eval, evaluation_qrels, run_file, ["-q", "-m", "map"])
                with open(Path(args.out).with_name(f"per_query_{run_file.stem}.csv"),
                          "w", newline="") as file:
                    writer = csv.writer(file)
                    writer.writerow(["query", "ap"])
                    writer.writerows(parse_per_query(output))

        table.sort(key=lambda row: row[1]["map"], reverse=True)
        with open(args.out, "w", newline="") as file:
            writer = csv.writer(file)
            writer.writerow(["rank", "run", *COLUMNS])
            for rank, (name, scores) in enumerate(table, start=1):
                writer.writerow([rank, name, *(fmt(scores[column], column) for column in COLUMNS)])

        name_width = max(len("run"), *(len(name) for name, _ in table))
        header = f"{'#':>3}  {'run':<{name_width}}  " + "  ".join(
            f"{column:>11}" for column in COLUMNS
        )
        print(header)
        print("-" * len(header))
        for rank, (name, scores) in enumerate(table, start=1):
            values = "  ".join(f"{fmt(scores[column], column):>11}" for column in COLUMNS)
            print(f"{rank:>3}  {name:<{name_width}}  {values}")
        print(f"\nLeague table written to {args.out}")
    finally:
        Path(temporary_qrels.name).unlink(missing_ok=True)


if __name__ == "__main__":
    main()
