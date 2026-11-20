# Tuning (ie.tcd.cs7is3.tuning)

`Tuner` opens one or more indexes once, scores each configuration in Java with trec_eval's definitions (MAP,
P@5, P@10, recall@1000) and searches stage by stage for the best one. It writes the run file of the winner, which
may be a fusion of several runs.

## What is tuned

| Stage | What | Values tried |
|---|---|---|
| index | which analyzer's index (when several are given) | each index |
| model | BM25; LM Dirichlet; DFR In-L, G-B, Ine-B, IF-B; IB LL and SPL; axiomatic F2-EXP, F2-LOG; DFI | k1 0.6-1.5, b 0.3-0.75, mu 500-2500, DFR/IB c 1-7 |
| query | weight of title / description / narrative terms | t 1-3, d 0-1, n 0-0.5 |
| title | extra weight for headline matches | 0-1 |
| lead | extra weight for matches in headline + first 120 words | 0-1 |
| phrase | proximity of adjacent title words | weight 0-0.4, window 2 or 8 |
| rm3 | feedback docs, terms, original-query weight, min feedback docs per term | 5-20, 10-40, 0.3-0.7, 1-3 |
| refine | model parameters again around the best values | k1 +-0.2, b +-0.1, mu x0.5-2, c x0.5-2, s 0.2-0.8 |
| fusion | best run of each model family / index, fused | CombSUM (min-max) and RRF, every subset of up to 5 runs |

## Changes compared with the first pipeline

- **Index content** (`IndexSchema`): `content` = headline + text (+ LA Times photo captions and subject terms);
  new `lead` field = headline + first 120 words. **Needs a re-index.**
- **Analyzers** (`AnalyzerFactory`): new `trec-porter`, `trec-kstem`, `trec-snowball` = news analyzer + ASCII
  folding + a larger function-word stop list.
- **Retrieval models** (`ModelFactory`): added `dfr-gb`, `dfr-ineb`, `dfr-ifb`, `ib-spl`, `axf2exp`, `axf2log`, `dfi`.
- **Query formulation** (`QueryBuilder`): weighted topic sections, TREC instruction words removed from
  descriptions and narratives, title words always kept, optional proximity and headline/lead clauses.
- **Feedback** (`Rm3`): RM3 relevance model instead of TF-IDF expansion.
- **Fusion**: combining runs from different models / analyzers usually adds a few MAP points.

## Commands

```bash
mvn clean package
J="java --enable-native-access=ALL-UNNAMED -Xmx6g -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar"

# 1. indexes, ~7 min and ~3 GB each (build as many analyzers as disk space allows)
$J ie.tcd.cs7is3.index.IndexMain data index-news   news-porter 4
$J ie.tcd.cs7is3.index.IndexMain data index-porter trec-porter 4
$J ie.tcd.cs7is3.index.IndexMain data index-kstem  trec-kstem  4

# 2. tuning, roughly 30-60 min with three indexes; a table is printed after each stage
$J ie.tcd.cs7is3.tuning.Tuner --index news=index-news,porter=index-porter,kstem=index-kstem \
   --topics topics --qrels qrels.assignment2.part1 2>&1 | tee tuning.log

# 3. re-create the winning run later (indexes must be given under the same names)
$J ie.tcd.cs7is3.tuning.Tuner --index news=index-news,porter=index-porter,kstem=index-kstem \
   --topics topics --qrels qrels.assignment2.part1 --config "$(cat results/tuning/best_config.txt)"
```

Outputs in `results/tuning/`: `best_run.txt` (TREC run file), `best_config.txt`, `per_topic_ap.tsv`,
`all_runs.tsv` (every configuration and fusion tried). `--stages` runs a subset, e.g. `--stages rm3,fusion`
with `--start "<label>"` to continue from an earlier result.

## Caveat for the report

The parameters are chosen on the same 50 topics they are evaluated on, so the best MAP is optimistic. Report it
as tuned on topics 401-450; held-out topics will score somewhat lower.
