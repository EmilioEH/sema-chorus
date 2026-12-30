# Privacy and secrets

Keep personal details, credentials, and signing keys off the public internet, out of logs, and out of the git repository.

## Code
- Scan outgoing web-search words with deterministic rules and block emails, phone numbers, street addresses, card numbers, license plates, tokens (`ghp_`, `github_pat_`, `sk-`, `AIza`), saved family names, and private project names.
- Refuse to commit `.jks`, `.keystore`, `.gguf`, `.apk`, `.env`, or token files, and redact tokens in error messages and fetched CI logs.
- Never follow HTTP `Authorization` headers across redirects to third-party hosts such as archive or log storage CDNs.
- If a search query cannot be safely cleaned, return a refusal instead of guessing whether a detail is private.

## Facts
- In the tool-picking dev test, Gemma 4 E2B leaked license plate `8KLM492` into a `web_search` query even though it stripped the street address (`docs/tool-picking-results.md`, 2026-12-29).
- The permanent signing key for `com.emilioeh.semachorus.preview` is never placed on GitHub in files, secrets, logs, caches, or artifacts (`app/README.md`, 2026-12-30).
- Web searches go to Parallel (free, no account, may keep queries) or Google's developer docs for Android coding questions (`app/README.md`, 2026-12-30).

## Judgment
- Explain plainly to the user when a lookup is blocked for privacy and suggest how to rephrase the question without personal details.
- Judge whether a pasted message contains sensitive context that belongs strictly in local notes rather than an external search.
- Decide which non-sensitive topic words to keep so a rewritten search still answers the user's actual question.
