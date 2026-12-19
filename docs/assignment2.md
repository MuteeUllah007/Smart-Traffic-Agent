# Assignment 2: "code at least 10 rules in your project's little language"

*(SE314 Software Construction, Dr. Sidra Sultana. The sheet's own dates read 23-11-2025 and 06-12-2025; confirm the real deadline and the
submission format with the instructor.)*

## What this project hands in

| The sheet asks for | Where it is |
|---|---|
| **At least 10 rules** coded in the little language | `rules/traffic.rules`: **11 rules** (explained in `docs/rules.md`) |
| **Syntax & grammar** (valid tokens, expressions, structure) | `src/main/antlr4/traffic/dsl/gen/TrafficPolicy.g4` |
| **Representation** (AST / data types) | `traffic.dsl.Expr` (condition tree), `Rule`, and `traffic.model.Command` (actions) |
| **Semantics & evaluation** (interpreting expressions into actions) | `Expr.eval`, `Rule.evaluate`, `traffic.engine.RuleEngine`; actions are carried out by `SystemGrid.apply` |
| External DSL: "own lexer, parser, interpreter" | ANTLR generates lexer and parser; `PolicyBuilder` (visitor) builds the AST; the engine interprets it |
| Examples of rules actually *running* | `mvn -q compile exec:exec` prints the command log; every rule fires at least once (summary table at the end) |

## Showing it works (2-minute demo)

1. `cat rules/traffic.rules`: "11 rules, each a different kind: threshold + duration, event, absence of data, compound, time window, cross-intersection."
2. `mvn -q compile exec:exec`: show **Rules: 11 loaded ... 0 problem(s)**, the command log, and the **Rule summary** (no "never fired").
3. Show error handling: copy the rules file, break one rule (e.g. delete a number), run with `-Drules=<file>`: the program reports `line N` and still runs the other rules.
4. Show a rule change without touching Java: change `extendGreen(A1, 15)` to `extendGreen(A1, 30)`, run again, point at the changed log line.

## Questions the sheet invites (and our answers)

* **Why a little language here?** Many similar declarative rules that operators want to change without recompiling; every rule is validated when loaded.
* **External or internal DSL?** External: own syntax with a generated lexer/parser (ANTLR), an AST and an interpreter.
* **What is the trade-off?** Up-front cost (grammar, visitor, evaluator, tests), a notation to learn, and the risk of *language creep*. We kept the language to what the 11 rules need (no variables, loops or arithmetic).
* **When would you not build one?** One-off logic, or problems a standard library or general-purpose language already serves well.
