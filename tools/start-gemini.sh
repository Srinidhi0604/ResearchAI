#!/usr/bin/env bash
# Start EvidenceLab on macOS using your Gemini API key from the Keychain.
# One-time setup (paste the key when prompted; it never touches a file):
#   security add-generic-password -s evidencelab-gemini -a "$USER" -w
# Optional overrides: GEMINI_MODEL, GEMINI_FALLBACK_MODEL, GEMINI_MAX_REQUESTS_PER_DAY,
#   GEMINI_MONTHLY_BUDGET_USD, GEMINI_PRICE_INPUT_PER_M, GEMINI_PRICE_OUTPUT_PER_M
set -euo pipefail
cd "$(dirname "$0")/.."

if ! GEMINI_API_KEY="$(security find-generic-password -s evidencelab-gemini -w 2>/dev/null)"; then
  echo "No Gemini key in Keychain. Run: security add-generic-password -s evidencelab-gemini -a \"\$USER\" -w" >&2
  exit 1
fi
export GEMINI_API_KEY
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"

# Check the key and model first (a free metadata call). The key goes via stdin so it never shows in `ps`.
model="${GEMINI_MODEL:-gemini-3.1-flash-lite}"
code=$(printf 'x-goog-api-key: %s\n' "$GEMINI_API_KEY" | curl -s -o /dev/null -w '%{http_code}' -H @- \
  "https://generativelanguage.googleapis.com/v1beta/models/$model")
if [ "$code" != "200" ]; then
  echo "Gemini check failed (HTTP $code) for model '$model'. 400/401/403: key rejected or not a Gemini API key from aistudio.google.com. 404: set GEMINI_MODEL to a model your key can use." >&2
  exit 1
fi
echo "Gemini key OK, model $model. Starting EvidenceLab on http://localhost:8080"
exec mvn -q spring-boot:run
