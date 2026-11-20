#!/usr/bin/env bash
# Part 4 end-to-end demo on Cranfield (stand-in until the TREC collection is parsed):
#   build -> sample index + queries + qrels -> grid of retrieval models -> league table
#
# Run from the repo root:   bash scripts/run_cranfield_demo.sh
# Expects Cranfield in data/cranfield/ (cran.all.1400, cran.qry, cranqrel)
# and trec_eval built in trec_eval/ (both folders are git-ignored).
set -euo pipefail

CRAN_DIR=${1:-data/cranfield}
TREC_EVAL=${2:-trec_eval/trec_eval}
SAMPLE=data/cranfield-sample
RUNS=results/cranfield

mvn -q clean package
JAR=$(ls target/trec-search-engine-*.jar | grep -v '^target/original-' | head -1)
RUN="java --enable-native-access=ALL-UNNAMED -cp $JAR ie.tcd.cs7is3.retrieval.RetrievalMain"

$RUN prepare-sample "$CRAN_DIR" "$SAMPLE"
$RUN grid "$SAMPLE/index" "$SAMPLE/queries.tsv" "$RUNS" --fields "title^2,content"
python3 scripts/evaluate.py --qrels "$SAMPLE/qrels.txt" --runs "$RUNS" \
    --trec-eval "$TREC_EVAL" --out results/cranfield_league_table.csv
