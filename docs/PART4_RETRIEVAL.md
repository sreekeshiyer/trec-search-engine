# Part 4: Retrieval Models, Scoring and trec_eval Pipeline

Owner: Nimish Vyas (Role 4)

This module takes a Lucene index and a file of queries, runs them with different
retrieval models and parameter settings, writes TREC-format run files
(1000 results per topic), and scores them all with `trec_eval` into a league table.

Until the TREC collection and topics are parsed by Roles 1–3, it runs on
**Cranfield** as a stand-in, so the whole pipeline can be shown working end to end.
It uses the project's existing `pom.xml` (Lucene 10.6.0, Java 25); no build changes are needed.

## Files

| File | Purpose |
|---|---|
| `src/main/java/ie/tcd/cs7is3/retrieval/RetrievalMain.java` | Command-line entry point (`prepare-sample`, `search`, `grid`) |
| `.../retrieval/ModelFactory.java` | Turns a spec such as `bm25:k1=0.9,b=0.4` into a Lucene Similarity |
| `.../retrieval/QueryRunner.java` | Runs the queries (multi-field, boosted) and writes the TREC run file |
| `.../retrieval/GridSearch.java` | Runs every model and parameter setting in the grid |
| `.../retrieval/AnalyzerFactory.java` | Placeholder analyzers until Role 2's analyzer is ready |
| `.../retrieval/CranfieldSample.java` | Builds a Cranfield index, `queries.tsv` and qrels in the Part 2 shape |
| `scripts/evaluate.py` | Scores every run with trec_eval and writes the league table |
| `scripts/run_cranfield_demo.sh` | One-command demo: build, index, grid, evaluate |

## What Part 4 needs from the other roles

| Input | Format | Provided by |
|---|---|---|
| Lucene index | Each document has a **stored** `docno` field holding the exact `<DOCNO>`, plus searchable text fields (e.g. `title` = headline, `content` = body) | Roles 1 and 2 |
| `queries.tsv` | One query per line: `topicNumber<TAB>query text`. The topic number must match the qrels. | Role 3 |
| Analyzer | The same analyzer that built the index, plugged into `AnalyzerFactory` | Role 2 |
| qrels | Standard TREC qrels: `topic 0 docno relevance` | Lecturers (20 Nov, then final) |

## One-time setup

Install the toolchain from the main README (Java 25, Maven 3.10.0+). Then, from the repo root:

```bash
# trec_eval, built inside the repo (trec_eval/ is git-ignored)
git clone https://github.com/usnistgov/trec_eval.git trec_eval
make -C trec_eval

# Cranfield sample data (data/ is git-ignored)
mkdir -p data/cranfield
wget -P data/cranfield http://ir.dcs.gla.ac.uk/resources/test_collections/cran/cran.tar.gz
tar -xzf data/cranfield/cran.tar.gz -C data/cranfield
```

## Run the Cranfield demo

```bash
bash scripts/run_cranfield_demo.sh
```

Or step by step:

```bash
mvn -q clean package
RUN="java --enable-native-access=ALL-UNNAMED -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.retrieval.RetrievalMain"

# 1. Cranfield index, queries.tsv and qrels.txt in the Part 2 shape
$RUN prepare-sample data/cranfield data/cranfield-sample

# 2a. One run with one model
$RUN search data/cranfield-sample/index data/cranfield-sample/queries.tsv bm25:k1=0.9,b=0.4 results/cranfield/bm25.txt --fields "title^2,content"

# 2b. Or the whole grid (one run file per setting)
$RUN grid data/cranfield-sample/index data/cranfield-sample/queries.tsv results/cranfield --fields "title^2,content"

# 3. League table, sorted by MAP
python3 scripts/evaluate.py --qrels data/cranfield-sample/qrels.txt --runs results/cranfield
```

For the production TREC collection, build the index and generate the baseline, PRF,
and all configured retrieval-model runs directly:

```bash
mvn -q clean package
java --enable-native-access=ALL-UNNAMED \
  -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar \
  ie.tcd.cs7is3.retrieval.RetrievalMain trec data topics index results
python3 scripts/evaluate.py --qrels qrels.assignment2.part1 --runs results
```

The command also writes `results/topics.tsv` for the grid-search input. The evaluation
script normalises Federal Register qrels identifiers before invoking
`trec_eval`, so identifiers containing a separator space match the canonical IDs in
the generated run files.

### On Windows (no WSL)

Everything runs natively except trec_eval, which needs a C compiler to build.
Build the executable with a native compiler or under WSL before running
`evaluate.py`; the script requires the official trec_eval executable.

```powershell
mvn -q clean package
$RUN = "ie.tcd.cs7is3.retrieval.RetrievalMain"
java --enable-native-access=ALL-UNNAMED -cp target\trec-search-engine-1.0.0-SNAPSHOT.jar $RUN prepare-sample data\cranfield data\cranfield-sample
java --enable-native-access=ALL-UNNAMED -cp target\trec-search-engine-1.0.0-SNAPSHOT.jar $RUN grid data\cranfield-sample\index data\cranfield-sample\queries.tsv results\cranfield --fields "title^2,content"
python scripts\evaluate.py --qrels data\cranfield-sample\qrels.txt --runs results\cranfield
```

## Retrieval models

| Spec | Model | Default parameters |
|---|---|---|
| `bm25:k1=…,b=…` | BM25 | k1 = 1.2, b = 0.75 |
| `vsm` | Classic TF-IDF vector space model | none |
| `lmd:mu=…` | Language model, Dirichlet smoothing | mu = 2000 |
| `lmjm:lambda=…` | Language model, Jelinek-Mercer smoothing | lambda = 0.7 |
| `dfr:c=…` | Divergence From Randomness (In + L + H2) | c = 1.0 |
| `ib:c=…` | Information-Based model (LL + DF + H2) | c = 1.0 |

The default grid (`GridSearch.defaultGrid()`) has 33 settings: VSM, BM25 over
k1 × b (5 × 4), LM Dirichlet over 5 values of mu, LM Jelinek-Mercer over
5 values of lambda, DFR and IB. One index serves every model, because they all
store the same document-length information at index time.

## Options

* `--fields "title^2,content"`: fields to search and their boosts (default `content`)
* `--top 1000`: results per topic (default 1000, as the brief requires)
* `--analyzer english|standard`: must match the analyzer that built the index (default `english`)

## Outputs (all under the git-ignored `results/`)

* `results/<set>/<run>.txt`: run files, `topic Q0 docno rank score runTag`
* `results/*league_table.csv`: every run ranked by MAP, with P@5, P@10, Recall@100, Recall@1000, MRR
* `results/per_query_<run>.csv` (with `--per-query`): average precision per topic, for significance tests

## Notes for Part 2

* The run file uses the stored `docno`, which is what the qrels are matched on.
* Only half of the qrels arrive on 20 November. Prefer settings that are good across
  the grid rather than the single best run on those topics, to avoid overfitting.
