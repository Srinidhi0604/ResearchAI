# Third-party components

The optional research agent uses [Feynman](https://github.com/Companion-Inc/feynman), installed as `@companion-ai/feynman` version 0.5.80. Feynman is distributed under the MIT license; its unmodified license is included in `tools/feynman/node_modules/@companion-ai/feynman/LICENSE`. Its dependencies retain their own licenses. Telemetry is disabled for agent runs launched by EvidenceLab.

Local inference uses [Ollama](https://github.com/ollama/ollama) and the Qwen3 4B model. Their respective licenses and notices apply. Downloaded runtime binaries, model weights, user papers and workspace records are excluded from source control.

External scholarly data is retrieved from DOI registries, OpenAlex, Crossref, Europe PMC and publisher sites. Paper access and reuse rights remain those of the original source. EvidenceLab does not bypass authentication or publisher access restrictions.
