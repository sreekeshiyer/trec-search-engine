# Role 2: Linguistic Analysis and Indexing

## Index fields

`IndexSchema` maps each article parsed by the Role 1 `CorpusReader` into the following Lucene fields.
The constants in `IndexSchema` are the single source of field names for indexing, topic queries, PRF and Part 4:

| Field | Type | Stored | Purpose |
|---|---|---:|---|
| `docno` | `StringField` | Yes | Exact TREC identifier for run-file/qrels matching |
| `title` | `TextField` | Yes | Headline/title retrieval |
| `content` | `TextField` | Yes | Article body and pseudo-relevance feedback term extraction |
| `byline` | `TextField` | Yes | Optional author retrieval |
| `source` | `StringField` | Yes | Exact collection name for filtering/reporting |
| `date` | `StringField` | Yes | Exact normalized date for filtering/reporting |

Empty optional values are omitted. `DOCNO` is never analyzed or normalized by
Lucene; the parser's value is stored as supplied.

## Analyzer experiments

`AnalyzerFactory` exposes the same analyzer for both indexing and query parsing:

| Name | Stop words | Stemming |
|---|---|---|
| `standard` | Lucene standard English set | None |
| `english` / `porter` | Lucene English set | Porter |
| `kstem` | Lucene English set | KStem |
| `snowball` | Lucene English set | English Snowball |
| `news-porter` / `news` | English set + `said`, `says`, `according` | Porter |
| `news-kstem` | English set + `said`, `says`, `according` | KStem |
| `news-snowball` | English set + `said`, `says`, `according` | English Snowball |

The news additions suppress frequent attribution language and are an
experimental option, not an assumed improvement. Compare the variants using
the same topics, retrieval model, and qrels; do not compare a query analyzer to
an index built with a different analyzer.

## Build an index

Build the project, then run `IndexMain <corpusDir> <indexDir> [analyzer] [threads]`:

```bash
mvn -q -DskipTests package
java --enable-native-access=ALL-UNNAMED -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar \
  ie.tcd.cs7is3.index.IndexMain data index/news-porter news-porter 8
```

The analyzer name is saved in the index commit; `App` refuses to search an index with a different analyzer.

The index is recreated at the requested path. Use different paths for analyzer
experiments, for example `index/porter`, `index/kstem`, and `index/snowball`.
