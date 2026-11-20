# Integration notes (Phase 1)

How the branches were combined into one pipeline, and what was changed.

## Where each part comes from

| Part | Source branch | Files |
|---|---|---|
| Corpus parsing (Role 1) | `feature/corpus-ingestion` (same as `main`) | `ingest/*`, `src/test/.../ingest/*`, fixtures, `docs/role1-corpus-ingestion.md` |
| Indexing (Role 2) | `Role-2` | `index/IndexSchema`, `IndexManager`, `IndexMain`, `retrieval/AnalyzerFactory`, `docs/ROLE2_INDEXING.md`, index tests |
| Topics, narrative filter, PRF (Role 3) | `main` | `topic/*`, `model/Topic` |
| Streaming run-file writer, App flow | `feature-ski` | `retrieval/TopicQueryRunner`, structure of `App` |
| Retrieval models, grid, evaluation (Part 4) | `part4-retrieval-eval` (same as `main`) | `retrieval/ModelFactory`, `QueryRunner`, `GridSearch`, `RetrievalMain`, `CranfieldSample`, `scripts/evaluate.py` |

## Fixes made while merging

1. **One parser.** `parser/DocumentParser` and `model/ParsedDocument` are removed. It left every LA Times and
   Federal Register document empty (~187k documents) and lost the FBIS body text. All indexing goes through
   `CorpusReader` -> `IndexSchema.toLuceneDocument`.
2. **One set of field names** in `IndexSchema`: `docno`, `title`, `content` (+ `byline`, `source`, `date`).
   The query formulator and PRF used `headline`/`title`/`content`; `headline` is gone (feature-ski's
   IndexManager had put the byline into it). Query boosts: `title^1.5`, `content^1.0`.
3. **No silent fallbacks.** Missing corpus folder, a folder with no corpus files, a missing topics file or a
   missing index now stop the run with an error. The 5 sample documents and the sample topic are gone.
   The topics path is `topics` in the repo root.
4. **Analyzer check.** `IndexManager` records the analyzer name in the index commit; `App` refuses to search an
   index with a different analyzer.
5. **PRF.** Reads the stored `title` and `content` fields. Expansion terms are added as `TermQuery`s instead of
   being formatted with `String.format("%.2f")` and re-parsed, which fixes the locale bug (`0,85` on some
   laptops) and avoids stemming a stem twice.
6. **Run files** are written with `Locale.ROOT`, streamed topic by topic, and `App` checks every topic got 1000
   results.
7. **`.gitignore`**: `/data/`, `/index/`, `/results/`, `/trec_eval/` are anchored to the repo root, so the
   `src/main/java/ie/tcd/cs7is3/index/` code folder is no longer ignored. `dependency-reduced-pom.xml` is ignored.
8. Removed `search/SearchPipeline` (replaced by `TopicQueryRunner`, which streams and uses `Locale.ROOT`),
   the stray `queries.tsv` and the generated `dependency-reduced-pom.xml`.

## Not changed

Analyzer choices (`AnalyzerFactory`), retrieval models and grid (`ModelFactory`, `GridSearch`), topic parsing
and the narrative filter are as their authors wrote them.
