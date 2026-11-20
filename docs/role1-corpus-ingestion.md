# Role 1 — Corpus Ingestion & Document Parsers

Package: `ie.tcd.cs7is3.ingest` (pure Java, no Lucene dependency).

## What it does
Reads the four collections under `data/`, splits each file into `<DOC>` blocks, cleans the SGML and returns one
`TrecDocument` per document with the **DOCNO stored verbatim** (only surrounding spaces trimmed), which is what
`trec_eval` matches against the qrels.

| Class | Purpose |
|---|---|
| `TrecDocument` | Parsed document: `docno`, `source`, `date` (ISO), `title`, `byline`, `text`, `extras` (map) |
| `Source` | The 4 collections (FT, FR94, FBIS, LATIMES), folder names, expected document counts |
| `Sgml` | Tolerant SGML helpers: split `<DOC>`s, extract/remove elements, strip tags & comments, decode entities |
| `TrecParser` | Base parser: reads a file (ISO-8859-1, `.gz` supported) and parses every `<DOC>` |
| `FinancialTimesParser`, `FederalRegisterParser`, `FbisParser`, `LaTimesParser` | One parser per collection |
| `CorpusReader` | Finds all corpus files, picks the parser, streams documents (sequential or multi-threaded) |
| `CorpusTool` | CLI: `stats` (corpus statistics table for the paper) and `sample` (inspect parsed docs) |

## How the indexer uses it
`IndexManager.buildIndex` (Role 2) streams every parsed document into Lucene through `IndexSchema.toLuceneDocument`:
```java
new CorpusReader(dataDir).forEachDocumentParallel(doc -> writer.addDocument(IndexSchema.toLuceneDocument(doc)), threads);
```
| Lucene field | From `TrecDocument` | Type |
|---|---|---|
| `docno` | `docno()` | `StringField`, stored (never analysed) |
| `title` | `title()` | `TextField`, stored |
| `content` | `text()` | `TextField`, stored (PRF reads it back) |
| `byline`, `source`, `date` | `byline()`, `source()`, `date()` | stored |

The consumer is called from several threads; `IndexWriter.addDocument` is thread-safe. Text keeps its original
case and punctuation: lower-casing, stop words and stemming belong in the analyzer.
`CorpusReader` throws an `IOException` if the data folder is missing or contains no corpus files, so the
pipeline never indexes an empty or wrong folder silently.

## Field mapping per collection
| Field | Financial Times | Federal Register | FBIS | LA Times |
|---|---|---|---|---|
| `docno` | `<DOCNO>` | `<DOCNO>` | `<DOCNO>` | `<DOCNO>` (**not** `<DOCID>`) |
| `title` | `<HEADLINE>` minus the `FT 14 MAY 91 /` prefix | all `<DOCTITLE>`s, else the untagged `<!-- PJG ITAG l=56 -->` block (most docs) | `<TI>`, plus the first `<TEXT>` line when the title was cut off | `<HEADLINE>` |
| `text` | `<TEXT>` | `<TEXT>` minus boilerplate (see below) | `<TEXT>` minus header lines | `<TEXT>` |
| `date` | `<DATE>` (yymmdd) | from DOCNO (FR940104 → 1994-01-04) | `<DATE1>` ("1 March 1994") | from DOCNO (LA010189 → 1989-01-01) |
| `byline` | `<BYLINE>` without "By" | – | – | `<BYLINE>` without "By" |
| `extras` | dateline, page | usdept, agency, action, summary, **partOf** (see below) | language, region | section, graphic (photo captions), type, subject, dateline |

### Federal Register titles
Long notices are split into several consecutive DOCs and only the first part has a title. Checked on the full
1994 data (`scripts/fr94_diag.py`, `scripts/fr94_diag2.py`): 12,316 DOCs have a title and 43,314 do not; of
these, 36,008 get a `partOf` title (below), 480 are issue cover pages (one per file), and the rest are empty DOCs or
parts with no detected title earlier in the same issue section (`stats` prints the exact split). `<PARENT>` cannot be used to find the first part
(it often points to the cover page or to a different notice), so the parser goes by file order: an untitled part
gets the nearest earlier title from the same issue section in `extra("partOf")`. `title` stays empty, so the
indexer can choose: index `partOf` in the title field, give it a lower weight, or ignore it.

## Cleaning rules (for the paper's preprocessing section)
1. **Encoding:** files are read as ISO-8859-1, which never fails on non-ASCII bytes (UTF-8 would).
2. **Markup:** SGML comments removed (the Federal Register's `<!-- PJG ... -->` typesetting codes); all remaining
   tags removed but their text kept (e.g. FBIS `<F P=106>`, LA Times `<P>`).
3. **Entities:** `&amp; &lt; &hyph; &blank; &sect; &para;`, numeric `&#65;` etc. decoded; unknown ones become a space.
4. **Whitespace:** all line breaks and runs of spaces collapsed to one space.
5. **Collection-specific boilerplate removed** (repeated in nearly every document, so it adds noise terms):
   - FT: the `FT  14 MAY 91 /` headline prefix.
   - FR94: `<FRFILING>` filing stamps, `<BILLING>` codes, `<CFRNO>`, `<RINDOCK>` docket numbers, and the labels
     `AGENCY: ACTION: SUMMARY: DATES: ADDRESSES: FOR FURTHER INFORMATION CONTACT: SUPPLEMENTARY INFORMATION:`.
   - FBIS: the `Language:`, `Article Type:`, `Document Type:` lines and markers such as `[Text]`, `[Excerpt]`.
6. **Skipped files:** READMEs (`read*`), `dtds/`, archives, hidden files. A file in an unexpected folder is
   assigned to a collection from its first DOCNO.
7. **Nothing is lower-cased, stemmed or stop-worded here** — that is the analyzer's job (Role 2), so the
   same parsed text can be used with any analyzer.

## Commands
```bash
mvn test                                    # unit tests on fixture files of each collection
mvn clean package
java -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.ingest.CorpusTool stats data results/corpus_stats.md
java -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.ingest.CorpusTool sample data FBIS 3
```
`stats` prints, per collection: files, documents (checked against the expected counts below), documents with
no text / no title / no date, mean, median and max length, total tokens, and checks that every DOCNO is unique.

Expected document counts: FT 210,158 · FR94 55,630 · FBIS 130,471 · LA Times 131,896 · **total 528,155**.

## Tests
`src/test/java/ie/tcd/cs7is3/ingest/` with fixtures in `src/test/resources/fixtures/corpus/` (small files in the
real SGML format of each collection, including the awkward cases: PJG comments, entities, unclosed FBIS `<F>`
tags, documents with no text, README/DTD files that must be skipped, `.gz` files).
