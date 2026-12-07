# EvidenceLab

A self-hosted student research workspace built with Spring Boot, Thymeleaf, PDFBox, and JBibTeX. It connects literature search, a saved library, DOI/PDF ingestion, screening, extraction, reports, routines, and workspace usage in one application.

## Start

Requires Java 17+ and Maven 3.8+:

```powershell
mvn spring-boot:run
```

Open http://localhost:8080 for the public landing page, or http://localhost:8080/workspace for the research app. The public navigation includes six solution pages, five industry pages, resources, example workflows, pricing, and a research landscape introduction. Spring Boot serves both the frontend and backend. Workspace records persist in `data/workspace.json`; source PDFs are stored locally under `data/pdfs`.

## Public pages

The landing page now links to `/industries/pharma`, `/industries/medtech`, `/industries/consumer-goods`, `/industries/policy`, and `/industries/academia`. Each page lists domain-specific research questions and starts a live OpenAlex literature search. `/resources`, `/customer-stories`, `/pricing`, and `/ai-for-pharma` provide original EvidenceLab content. The customer page contains example workflows, not invented testimonials. The AI-for-pharma page explains how to build a literature landscape from the current tools; it does not claim to contain a curated vendor market map.

## Workflows

1. **Search** OpenAlex for papers, then save relevant DOIs to the library. You can also paste a DOI directly.
2. **Ingest** a DOI list or BibTeX file with matching PDFs. The app retrieves BibTeX from doi.org, parses metadata, tries available abstracts and open access full text, and extracts paper sections.
3. **Review** a question and eligibility criteria, then include or exclude library papers with reasons. Included papers and extracted fields appear in the review.
4. **Report** on the saved library. The report assembles source-linked abstracts, conclusions, and findings for inspection.
5. **Agent** combines OpenAlex semantic search with broad text search, ranks up to 1,000 indexed candidates against the question, screens source text for relevance, and produces a DOI-linked brief from a smaller source set.
6. **Routines** rerun a literature query daily or weekly while the server is running and save newly found papers.
7. **Team & usage** shows workspace counts and a named member roster.

The ingestion comparison table supports inline correction, evidence snippets, CSV export, and `references.bib` download.

## Research agent workspace

Open `/app/agent` (the older `/agent` link redirects there). The three-pane workspace shows saved sessions on the left, the submitted question and actual search/read/draft progress in the center, and a selectable artifact canvas on the right. Completed runs provide a cited report, a sortable/filterable evidence table, and a chart derived from retrieved text. When a source explicitly reports an odds ratio and confidence interval, the chart uses those values; otherwise it shows source-text availability rather than inventing a research result. Citation pills, table cells, and chart points open the stored source passage and DOI. Downloads include Markdown, CSV, BibTeX, chart PNG, and browser Print / Save as PDF.

The composer accepts PDF and BibTeX attachments and saves parsed papers to the library. Fast mode assembles source excerpts without a model; Balanced sends up to 24 screened sources to the configured model; Deep sends up to 40 and can consume more of the OpenRouter free request allowance. The timeline reports candidate and selected-source counts. The model sees abstracts, conclusions, and a relevant PDF passage when available. This workspace currently creates a new saved run for each submitted question, so multi-turn follow-up in one session and slide generation are still pending.

## AI configuration

OpenRouter powers structured paper extraction and source-grounded research briefs. In PowerShell, set `$env:OPENROUTER_API_KEY='your-key'`, build the jar, then run `tools/start-openrouter.ps1`. This machine also accepts a key encrypted for the current Windows user in `data/openrouter-key.dpapi`; the start script decrypts it into its process environment. The default is `nvidia/nemotron-3.5-super-vl:free`; override with `tools/start-openrouter.ps1 -Model 'provider/model:free'`. If the selected model fails to return a cited answer, the app retries through `openrouter/free`, then presents a clearly labeled source excerpt brief if AI synthesis is unavailable. The key is ignored by version control and is not saved in the application workspace. OpenRouter's free endpoints have request limits and availability can change. Uploaded paper excerpts are sent to OpenRouter and its model provider.

The extractor asks for abstract focus, conclusion, contributions, gaps, and future work, then checks that every returned evidence quote occurs in supplied text. Existing `OPENAI_API_KEY`/`OPENAI_BASE_URL`/`OPENAI_MODEL` or local Ollama settings still work when `OPENROUTER_API_KEY` is absent. OpenRouter takes precedence when its key is set.

## Prototype boundaries

This is a connected local prototype, not a full Elicit equivalent. Discovery currently uses OpenAlex's 50-result semantic endpoint, up to 1,000 OpenAlex text-search results, and the user's local library, with Crossref as a fallback. Local title/abstract/full-text scoring ranks candidates; the model receives at most 24 or 40 records to screen and synthesize, depending on mode. It does not run an LLM screening call over every candidate or guarantee exhaustive systematic-review recall. Search is limited by OpenAlex coverage and availability, and many records have abstracts only. Elicit's proprietary corpus, embeddings, ranking and screening models are not reproduced. The member roster does not provide user accounts, permissions, or simultaneous editing. Figure interpretation, slide generation, independent dual review, a curated pharma vendor database, and production scale limits are not implemented. Free model availability and limits can change.

## Local AI and Feynman

On a new Windows checkout, install Java 17+, Maven, Python 3, and Node/npm, then run `powershell -ExecutionPolicy Bypass -File tools/setup-local.ps1`. This downloads a project-local Node runtime, Feynman, Ollama, and the initial local model.

Run `powershell -ExecutionPolicy Bypass -File tools/start-local.ps1` after building. This starts the local Ollama runtime if needed and configures extraction to use the `evidencelab-local` model through `http://127.0.0.1:11434/v1`. Model weights live under `data/ollama-models`. No hosted AI key is required. The initial local profile uses Qwen3 0.6B to validate the pipeline with a small download; it is a limited model whose interpretations require close review. A Qwen3 4B profile is also configured for an upgrade once its weights are available. GPU/runtime or model failures fall back to visibly labeled source excerpts.

Feynman 0.5.80 is installed under `tools/feynman`, with Node 22.22.0 in `tools/feynman-runtime`. Use `tools/feynman.ps1 status` to inspect its project-local configuration. The agent uses a direct OpenRouter request when a key is available because the Feynman CLI sometimes spent its output limit on hidden reasoning without returning a cited answer. Without OpenRouter, it can use the configured local Feynman provider; evidence excerpts remain available without a model. Agent runs execute asynchronously and retain source snapshots in `data/agent-runs`. Model output needs human review; quoted extraction evidence is checked against supplied text, which does not prove every interpretation is correct.

## Batch paper validation

Visit `/imports` to upload an `.xlsx` paper list with Paper Title, Publication Year, DOI, and Full-Text / Source Link columns. Each row remains in the library while up to four retrieval workers check its DOI metadata and available full text. The page shows missing abstracts/conclusions, unverified DOIs, and substantial title mismatches. The publisher pass checks page DOI metadata before accepting a conclusion. The local extraction button processes available source text one paper at a time.

Search combines OpenAlex semantic matches with up to 1,000 OpenAlex text-search records and matching papers from your local library; it uses Crossref only when public-corpus results are sparse. OpenAlex's text endpoint ranks its own results; this application then locally scores title, abstract, and available full text. It does not perform Elicit-style LLM reranking across all 1,000 results. ClinicalTrials.gov, subscription integrations, and a clinical-trial search interface remain unimplemented.

Source PDFs are stored under `data/pdfs`; paper text and findings persist in `data/workspace.json`. Papers without a DOI are retained by a local identifier. `/ingest` and exports can read the saved library in a new browser session. Official DOI-negotiated BibTeX is retained when available, with generated citations used as fallback.

For a stronger local model, resume `tools/ollama/ollama.exe pull qwen3:4b` while the local server is running, then use `tools/start-local.ps1 -Model qwen3:4b` and `tools/feynman.ps1 model set ollama/qwen3:4b`.

Verification commands (from the project directory):

```powershell
python tools/run_regressions.py
python tools/validate_corpus.py
java -cp 'target/classes;.codex-review/test-libs/*' tools/BibliographyCheck.java
```

`CORPUS_VALIDATION.md` records the latest per-paper results for the supplied spreadsheet. External access results can change. The offline regressions use a temporary workspace and a deliberately incorrect test-model response to check that unsupported evidence is rejected.

The local model summarizes one retrieved field excerpt at a time. The application assembles the five fields, attaches the exact excerpt, rejects unsupported numeric additions, and verifies quote presence again before saving. Missing source fields remain explicitly missing. Research brief DOI citations are checked against the supplied source list, and source cards retain the text used. Citation checks do not establish interpretation accuracy.
