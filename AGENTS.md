# AGENTS.md — smart-traffic

## Project & Environment
- Java / Maven / ANTLR4 project in `~/Downloads/smart-traffic`.
- Target Java 17+ (use `<maven.compiler.release>` in `pom.xml`, not legacy source/target 5).
- Grammar lives under `src/main/antlr4/traffic/dsl/gen/TrafficPolicy.g4`.

## Build & Run Commands
- Tests: `mvn clean test` (or `mvn -o test` when offline)
- Single test: `mvn test -Dtest=IntersectionTest`
- Demo: `mvn -q compile exec:exec`
- Fallback if Maven fails: `scripts/dev-build.sh test`

## Strict Guardrails
- Do NOT make speculative refactors or edit unrelated Java/grammar/doc files.
- Always revert temporary mutations (`rules/traffic.rules`, bug-reproduction edits) after capturing output.
- Do NOT run destructive git commands or fabricate partner commits/PR reviews.
- Report exact terminal output for failures and diffs—do not summarize away error lines.