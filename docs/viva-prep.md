# Viva preparation

## How to study this project (in this order)

1. Run it: `mvn test`, then `mvn -q compile exec:exec`. Read the output of the demo until you can explain every line of the command log.
2. Read `rules/traffic.rules` and `docs/rules.md`.
3. Read the code in the order the repository was built: `model` -> `grid` + `routing` -> `dsl` -> `engine`. For each class read the **Javadoc first** (contract, AF, RI, thread-safety argument), then the code, then its test.
4. Break something on purpose (see `docs/bug-log.md`, "Reproduce it yourself"), watch the test fail, and fix it. If you can do this for all four bugs you understand the system.
5. Read `docs/report.md` against the code. Anything you cannot explain, ask about.

## Questions you should expect, with short answers

**Immutability and contracts**
1. *Why is `TelemetryRecord` immutable?* It crosses thread boundaries; an immutable object can be shared without locks and can never be seen half-changed.
2. *What is a defensive copy and where is it?* The constructor stores `List.copyOf(laneQueues)`, an unmodifiable copy, so the caller's later changes cannot reach the record. It copies first and validates the copy, so the list cannot change between the check and the store.
3. *Precondition vs postcondition?* "Requires" is what the caller must guarantee (`seconds > 0`); "Effects" is what the method guarantees (`green = min(old + seconds, 90)`). We state it declaratively: what is true, not the steps.

**Testing**
4. *How did you choose test inputs?* Equivalence partitioning of each contract plus boundary values: e.g. `extendGreen`: invalid (0, -1), normal (1-59), exactly at the limit (60), beyond (61, `Integer.MAX_VALUE`, which also checks overflow).
5. *How do you know your tests are good?* Mutation testing: we deliberately broke the code in 13 ways and checked a test fails each time. One mutation was *not* caught at first (removing a lock), which exposed a weak test (bug 3).

**Recursion**
6. *Base cases of the route search?* Arrived at the goal; no unvisited unblocked neighbour. *Why does it terminate?* Each call adds a new intersection to the path; the path cannot exceed 6 intersections.
7. *Is it efficient?* No: it explores all simple paths (exponential in general). Fine for 6 nodes; a real city needs Dijkstra.

**ADTs**
8. *AF and RI of `Intersection`?* AF: the intersection named `id` with that green time, cycle, mode, walk phases, last-heard time and recent readings. RI: green in [10, 90], window size <= 10, readings belong to this intersection in time order, `lastSeen` equals the newest reading's time, no nulls.
9. *Where is `checkRep` called?* `assert checkRep()` at the start and end of every public method. It is private and returns a boolean. Tests also call it by reflection after 5 000 random operations.
10. *What is rep exposure and how do you prevent it?* Handing out a reference to internal mutable state. Fields are private; `recentReadings` returns a fresh unmodifiable copy; a reflection test checks no public method returns the deque.

**Language and parsing**
11. *Walk through what happens to the text of a rule.* Lexer -> tokens -> parser -> parse tree -> `PolicyBuilder` visitor -> AST (`Rule`, `Expr`, `Command`) -> semantic checks (unknown intersection, duplicate name).
12. *Parse tree vs AST?* The parse tree mirrors the text (every token, every grammar rule); the AST mirrors the meaning (a `Compare` object, not tokens).
13. *How is operator precedence defined?* By the order of the alternatives in the `expr` rule: `not`, then `and`, then `or`.
14. *What happens on a syntax error?* An error listener collects the message with its line number; ANTLR resynchronises; rules whose subtree has no error are kept. The program never crashes (a 500-case random test checks this).
15. *Why is the rule called `ruleDef`?* A parser rule named `rule` generates a class `RuleContext` that clashes with ANTLR's own.
16. *Why a DSL at all?* See `docs/assignment2.md`.

**Concurrency**
17. *Message passing or shared memory?* Both: queues between the replayer and the zone workers (message passing); the shared `SystemGrid` between workers (shared memory).
18. *Why can't two threads lose an update on an intersection?* Every public method is `synchronized` on the same object, so each is atomic; there is one lock, so no deadlock.
19. *Is the whole rule atomic?* No: check-then-act spans several calls. Each command is atomic and keeps every invariant; that is the guarantee we claim and we say so.
20. *What was the hardest bug?* Bug 2: a cross-zone rule evaluated by two threads on possibly stale data. Fix: rule ownership. (Or bug 1: a tick processed before the readings of the same instant.)
21. *What does `awaitIdle` do and why can it not hang?* It waits until `pending` (submitted minus finished events) is 0. `pending` is incremented before queueing and decremented after handling; the check and the wait happen under a lock that the last worker also takes to signal, so no signal is lost. Workers survive any `RuntimeException` or `AssertionError`, so `pending` always falls to 0 (bug 4).
22. *Why event time?* The rules mention clock times and silence; using the data's timestamps makes runs repeatable and lets us replay a day in milliseconds.

**Teamwork and process**
23. *Show me your Git history.* Feature branches, atomic commits, merged PRs, each with a written review by the other person.
24. *What did you learn from the review?* (Prepare one real example from your own PR comments.)
25. *What would you do next?* Dijkstra routing, rule priorities or an `else` branch (weighing language creep), a real sensor feed behind the `Event` / `EventHandler` seam.

## Practice

* Pick a rule and change its threshold; predict the effect on the log before you run it.
* Add a twelfth rule (for example `shortenGreen(B3, 5)` when `queue(B3) < 2 for 3 readings`) and write its test.
* Explain the sequence diagram in `docs/uml.md` aloud without looking at it.
