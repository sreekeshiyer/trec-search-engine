# TREC Search Engine (CS7IS3)

**CS7IS3 Continuous Assessment Part 2** group assignment (indexing and searching the aggregated TREC news collection and evaluating runs with `trec_eval`).

---

## Tech Stack & Versions

| Component | Target Version | Notes |
| --- | --- | --- |
| **Java** | **25 (LTS)** | Compiled with `<maven.compiler.release>25</maven.compiler.release>` |
| **Apache Maven** | **3.8.0+** | Enforced in `pom.xml` via `maven-enforcer-plugin` (`3.7.0`) |
| **Apache Lucene** | **10.6.0** | `lucene-core`, `lucene-analysis-common`, `lucene-queryparser` |

---

## Project Structure

```text
trec-search-engine/
├── .gitignore
├── pom.xml
├── README.md
├── data (** download this from Google Drive - unzip Assignment Two.zip content to this folder)
└── src/
    └── main/
        └── java/
            └── ie/
                └── tcd/
                    └── cs7is3/
                        └── App.java
```

---

## Prerequisites & Toolchain Setup

You will need **Java 25 (LTS)**, **Apache Maven 3.10.0+**, and **Git** installed locally.

### Option A: macOS (Homebrew)

```bash
brew install openjdk@25 maven git
```

Add OpenJDK 25 to your shell environment if Homebrew warns that it is keg-only (check `brew info openjdk@25` for the exact path on your Mac, typically on Apple Silicon):

```bash
echo 'export PATH="/opt/homebrew/opt/openjdk@25/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc
```

### Option B: Linux / macOS (SDKMAN!)

[SDKMAN!](https://sdkman.io/) makes it easy for everyone on the team to stay on the exact same JDK and Maven versions:

```bash
curl -s "https://get.sdkman.io" | bash
source "$HOME/.sdkman/bin/sdkman-init.sh"

sdk install java 25-tem
sdk install maven 3.8.0
```

### Option C: Ubuntu / Debian VM (Manual / `apt`)

Ubuntu's default `apt` repositories often ship older Maven (`3.8.x`/`3.9.x`). Install Temurin JDK 25 (via [Adoptium](https://adoptium.net/)) and the latest Apache Maven `3.10.0` binary archive from [maven.apache.org](https://maven.apache.org/download.cgi), or use SDKMAN! above.

### Verify Installation

```bash
java -version
mvn -version
git --version
```

Both `java -version` (25.x) and `mvn -version` (3.10.0+, running on Java 25) should reflect the versions configured in `pom.xml`.

> **Note on `maven-enforcer-plugin`:** `pom.xml` enforces Maven `>= 3.10.0` and Java `>= 25`. If a teammate or evaluation environment temporarily uses an older Maven (e.g., `3.9.x`), you can bypass the check for a single run with `mvn -Denforcer.skip=true <goal>` (Java 25+ is still required to compile `release 25` bytecode).

---

## Getting Started

### 1. Clone the Repository

```bash
git clone <your-github-repo-url>
cd trec-search-engine
```

### 2. Compile the Project

Download Lucene `10.6.0` dependencies and compile the boilerplate source:

```bash
mvn clean compile
```

### 3. Run the Boilerplate Application

Run directly via the Exec Maven Plugin:

```bash
mvn exec:java
```

Expected output:

```text
TREC Search Engine (Apache Lucene 10.6.0 / Java 25)
Total hits: 1
DOCNO=LA010189-1 | score=... | content=Los Angeles Times article covering information retrieval and news indexing.
```

### 4. Build and Run the Executable Fat JAR

Package a shaded JAR (with Lucene SPI service descriptors merged automatically):

```bash
mvn clean package
java --enable-native-access=ALL-UNNAMED -jar target/trec-search-engine-1.0.0-SNAPSHOT.jar
```

> **Why `--enable-native-access=ALL-UNNAMED`?**
> Apache Lucene 10 uses Java's Foreign Function & Memory API (`MemorySegment`) in `MMapDirectory` / `PosixNativeAccess` when reading disk-backed indexes. On Java 24+, passing `--enable-native-access=ALL-UNNAMED` prevents JVM warnings about restricted native method access from the unnamed module.

### 5. Run the full TREC pipeline

After packaging, the production command builds the full index and writes BM25 baseline,
pseudo-relevance-feedback, VSM, BM25-grid, language-model, DFR, and IB runs for all
topics in the supplied topics file:

```bash
java --enable-native-access=ALL-UNNAMED \
  -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar \
  ie.tcd.cs7is3.retrieval.RetrievalMain trec data topics index results
```

The generated files are written to `results/`, including
`run_bm25_baseline.txt`, `run_bm25_prf.txt`, and one `.txt` file per grid setting.
Evaluate them with:

```bash
python3 scripts/evaluate.py \
  --qrels qrels.assignment2.part1 \
  --runs results \
  --out results/league_table.csv
```
Federal Register identifiers are canonicalised consistently when indexing and when
the qrels are passed to `trec_eval`, including the source format that contains a
space in the identifier.

---

## Publishing to GitHub (Initial Repo Setup)

If you have not initialized Git yet, run the following from the `trec-search-engine/` directory:

```bash
git init -b main
git add .
git commit -m "chore: initialize Lucene 10.6.0 / Java 25 / Maven 3.10.0 boilerplate"
git remote add origin <your-github-repo-url>
git push -u origin main
```

---

## Team Development Notes (Next Steps)

### Role 2: Indexing and Analyzer Experiments

The batch index builder and analyzer variants are documented in
[docs/ROLE2_INDEXING.md](docs/ROLE2_INDEXING.md). Use a separate output directory
for each analyzer comparison and pass the same analyzer name to the retrieval
pipeline.

- **Keep large files out of Git:** `.gitignore` excludes `data/`, `index/`, `results/`, `trec_eval/`, and archive files (`*.tar.gz`, `*.zip`, etc.) so the TREC document collection and generated Lucene indexes are never pushed to GitHub.
- **Document IDs (`DOCNO`):** Ensure `DOCNO` is stored verbatim (e.g., via `StringField`) so evaluation outputs match the official QRels in `trec_eval` (rather than `DOCID`).
- **Results format:** Output up to `1000` ranked documents per topic in standard 6-column TREC format for `trec_eval`.
- **Mandatory Group Journal:** Maintain your team's project activity journal from the start of the assignment (meeting dates, attendees, roles, summaries, and individual code/paper contributions).
