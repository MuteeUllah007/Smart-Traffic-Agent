# Git workflow: building the repository and getting it reviewed

The rubric grades the **Git history** (feature branches, atomic commits, merged pull requests with written peer reviews), so the history
has to be real. This guide gives you a workflow in which every step is something you actually do: read a piece, run its tests, commit it,
have your partner review it.

## 0. Ground rules (read this first)

* **Commit dates are real.** Never backdate commits and never rewrite history to make it look different from what happened.
* **Each of you commits your own stages under your own name** (`git config user.name` / `user.email` on your own machine). The pull-request
  reviews must be written by the person who did *not* write the code, and they must be genuine: read the code, run it, ask real questions.
* **Understand before you commit.** You will be asked about any line in the viva. Reading a stage (its Javadoc, then its tests) before you commit it is the point of the workflow.
* **Say how you worked.** The package you received contains finished code and tests. The staged history shows the order in which *you* read, ran and integrated it;
  it must not be described as the order in which it was originally written. Also check your course's policy on AI assistance and follow any disclosure rule.

## 1. Who does what (a relay between two people)

| Stage | Branch | Owner | Reviewer |
|---|---|---|---|
| 1 | `feature/model-dtos` | Person A | Person B |
| 2 | `feature/road-network-and-routing` | Person B | Person A |
| 3 | `feature/intersection-adt` | Person A | Person B |
| 4 | `feature/grammar-and-ast` | Person B | Person A |
| 5 | `feature/rule-engine` | Person A | Person B |
| 6 | `feature/concurrent-agent` | Person B | Person A |
| 7 | `docs/report-and-diagrams` | both (A: report, UML; B: rules reference, bug log) | each other |
| 8-11 | `bugfix/*` (see section 5) | A and B | each other |

Stages depend on each other in a line (model -> roads -> intersection -> grammar -> engine -> agent), so each branch is created **from the previous branch**
(a "stack"). That is why one branch has to reach the next person: see section 3.

## 2. One-time setup (both of you)

```bash
sudo apt install openjdk-17-jdk maven git          # Ubuntu
unzip smart-traffic.zip -d ~/smart-traffic-dist    # the finished project: your read-only SOURCE, not a git repo
```

**Person A** creates the repository:

1. On GitHub: New repository `smart-traffic` (empty, no README), add Person B as a collaborator.
2. Locally:

```bash
mkdir ~/smart-traffic && cd ~/smart-traffic && git init -b main
DIST=~/smart-traffic-dist
take() { for f in "$@"; do mkdir -p "$(dirname "$f")"; cp "$DIST/$f" "$f"; done; }
take pom.xml .gitignore README.md scripts/dev-build.sh
git add -A && git commit -m "Add Maven build, .gitignore, README and offline build script"
git remote add origin git@github.com:<your-user>/smart-traffic.git
git push -u origin main                             # the ONLY push needed up front: B needs a common starting point
```

**Person B:** `git clone git@github.com:<your-user>/smart-traffic.git ~/smart-traffic`.

**Both** put this helper in every terminal you use (it copies files from the finished project into your repo):

```bash
cd ~/smart-traffic
DIST=~/smart-traffic-dist
take() { for f in "$@"; do mkdir -p "$(dirname "$f")"; cp "$DIST/$f" "$f"; done; }
```

## 3. The study-and-commit loop (repeat for each stage)

For each stage in section 4, the owner does the following. Example for stage 1 (`feature/model-dtos`):

```bash
git switch -c feature/model-dtos                    # stage 1 branches from main; stage n branches from stage n-1's branch
# 1. READ the contracts and tests first (the Javadoc is the specification)
# 2. commit 1: the tests. They cannot compile yet because the code does not exist: that is the "red" step.
take src/test/java/traffic/TestData.java src/test/java/traffic/TelemetryRecordTest.java src/test/java/traffic/CommandAndLogTest.java
git add -A && git commit -m "Add tests for TelemetryRecord, commands and event log, derived from the contracts"
# 3. commits 2..n: the implementation, a logical piece at a time
take src/main/java/traffic/model/Checks.java src/main/java/traffic/model/TelemetryRecord.java
git add -A && git commit -m "Add immutable TelemetryRecord with defensive copy"
...
# 4. after the last commit of the stage the whole stage must pass:
mvn test            # or: scripts/dev-build.sh test
```

Use the commit messages given in section 4 (or better ones in your own words). A commit should do one thing and say what it does.

**Getting the previous stage to the next person.** The easy way, and the one I recommend: **push each stage branch as soon as it is finished**
(`git push -u origin feature/model-dtos`); the next owner runs `git fetch && git switch -c feature/road-network-and-routing origin/feature/model-dtos`.
Pushing a branch is not merging it: the reviews and merges still happen at the end (section 6).

If you would rather push *everything at the end*, you can: either do all the stages together on one computer, switching `git config user.name`/`user.email`
to whoever owns the stage, or hand work over privately with a bundle (`git bundle create stage1.bundle main..feature/model-dtos`, send the file,
`git fetch stage1.bundle feature/model-dtos:feature/model-dtos`). Both are fine; what matters is that each stage is committed by the person who did it.

## 4. The stages

Counts are what `scripts/dev-build.sh test` prints; Maven may differ by a few because it counts parameterized tests slightly differently.

### Stage 1: Immutable data model  (`feature/model-dtos`, Person A)

Branch from `main`. After the last commit, all tests pass (33 tests in total at this point).

**Commit 1:** `Add tests for TelemetryRecord, commands and event log, derived from the contracts`
```bash
take src/test/java/traffic/TestData.java \
     src/test/java/traffic/TelemetryRecordTest.java \
     src/test/java/traffic/CommandAndLogTest.java
git add -A && git commit -m "Add tests for TelemetryRecord, commands and event log, derived from the contracts"
```
**Commit 2:** `Add immutable TelemetryRecord with defensive copy`
```bash
take src/main/java/traffic/model/Checks.java \
     src/main/java/traffic/model/TelemetryRecord.java
git add -A && git commit -m "Add immutable TelemetryRecord with defensive copy"
```
**Commit 3:** `Add sealed Command hierarchy and Cycle`
```bash
take src/main/java/traffic/model/Cycle.java \
     src/main/java/traffic/model/Command.java
git add -A && git commit -m "Add sealed Command hierarchy and Cycle"
```
**Commit 4:** `Add immutable EventLog and thread-safe EventJournal`
```bash
take src/main/java/traffic/model/EventLog.java \
     src/main/java/traffic/model/EventJournal.java
git add -A && git commit -m "Add immutable EventLog and thread-safe EventJournal"
```
**What the reviewer should look for:**
* Is every field `private final`? Does the constructor copy the lane list *before* validating it, and why does that order matter?
* Do the contracts (`Requires:` / `Effects:`) say what is true afterwards, not how it is done?
* Do the tests cover both sides of every boundary (0 and -1, 200 and 200.1, ...)?

### Stage 2: Road network ADT and recursive routing  (`feature/road-network-and-routing`, Person B)

Branch from `feature/model-dtos`. After the last commit, all tests pass (46 tests in total at this point).

**Commit 1:** `Add tests for RoadNetwork and RouteFinder`
```bash
take src/test/java/traffic/RoadNetworkAndRouteTest.java
git add -A && git commit -m "Add tests for RoadNetwork and RouteFinder"
```
**Commit 2:** `Add immutable RoadNetwork ADT with AF, RI and checkRep`
```bash
take src/main/java/traffic/grid/RoadNetwork.java
git add -A && git commit -m "Add immutable RoadNetwork ADT with AF, RI and checkRep"
```
**Commit 3:** `Add recursive RouteFinder with backtracking`
```bash
take src/main/java/traffic/routing/RouteFinder.java
git add -A && git commit -m "Add recursive RouteFinder with backtracking"
```
**What the reviewer should look for:**
* Does the rep invariant of `RoadNetwork` (symmetric roads, no self loops) match what the constructor checks and what `checkRep` checks?
* Name the base cases of `search`. Why does it terminate?
* Is the tie-breaking rule documented and tested?

### Stage 3: Intersection ADT and SystemGrid  (`feature/intersection-adt`, Person A)

Branch from `feature/road-network-and-routing`. After the last commit, all tests pass (83 tests in total at this point).

**Commit 1:** `Add tests for Intersection: partitions, invariant, rep exposure, concurrency`
```bash
take src/test/java/traffic/IntersectionTest.java
git add -A && git commit -m "Add tests for Intersection: partitions, invariant, rep exposure, concurrency"
```
**Commit 2:** `Add Intersection ADT (thread-safe, with AF/RI/checkRep)`
```bash
take src/main/java/traffic/grid/Mode.java \
     src/main/java/traffic/grid/Intersection.java
git add -A && git commit -m "Add Intersection ADT (thread-safe, with AF/RI/checkRep)"
```
**Commit 3:** `Add SystemGrid: shared city state and command execution`
```bash
take src/main/java/traffic/grid/SystemGrid.java
git add -A && git commit -m "Add SystemGrid: shared city state and command execution"
```
**What the reviewer should look for:**
* Is `assert checkRep()` at the start and the end of every public method? Does any method return internal state?
* Why do the `extendGreen`/`shortenGreen` methods return a `GreenChange` instead of the new value?
* Is the thread-safety argument in the class Javadoc true of the code? (every public method synchronized, one lock)

### Stage 4: Grammar, AST, visitor and error recovery  (`feature/grammar-and-ast`, Person B)

Branch from `feature/intersection-adt`. After the last commit, all tests pass (178 tests in total at this point).

**Commit 1:** `Add tests for the parser, AST and the semantics of the 11 rules`
```bash
take src/test/java/traffic/Fixtures.java \
     src/test/java/traffic/PolicyParserTest.java \
     src/test/java/traffic/RuleSemanticsTest.java
git add -A && git commit -m "Add tests for the parser, AST and the semantics of the 11 rules"
```
**Commit 2:** `Add TrafficPolicy grammar and the 11 rules`
```bash
take src/main/antlr4/traffic/dsl/gen/TrafficPolicy.g4 \
     rules/traffic.rules
git add -A && git commit -m "Add TrafficPolicy grammar and the 11 rules"
```
**Commit 3:** `Add AST (Expr, Rule) and evaluation context`
```bash
take src/main/java/traffic/dsl/Cmp.java \
     src/main/java/traffic/dsl/Metric.java \
     src/main/java/traffic/dsl/Flag.java \
     src/main/java/traffic/dsl/Context.java \
     src/main/java/traffic/dsl/Expr.java \
     src/main/java/traffic/dsl/Rule.java \
     src/main/java/traffic/dsl/GridContext.java
git add -A && git commit -m "Add AST (Expr, Rule) and evaluation context"
```
**Commit 4:** `Add ANTLR visitor and error-recovering PolicyParser`
```bash
take src/main/java/traffic/dsl/PolicyBuilder.java \
     src/main/java/traffic/dsl/ParseResult.java \
     src/main/java/traffic/dsl/PolicyParser.java
git add -A && git commit -m "Add ANTLR visitor and error-recovering PolicyParser"
```
**What the reviewer should look for:**
* Why are the alternatives of `expr` in the order `not`, `and`, `or`? What would change if they were swapped?
* Why is the parser rule called `ruleDef`? (ANTLR generates a class `RuleContext` for a rule named `rule`.)
* What does the parser do with a broken rule between two good ones, and which test proves it?

### Stage 5: Rule engine (sense, decide, act)  (`feature/rule-engine`, Person A)

Branch from `feature/grammar-and-ast`. After the last commit, all tests pass (192 tests in total at this point).

**Commit 1:** `Add tests for the rule engine`
```bash
take src/test/java/traffic/RuleEngineTest.java
git add -A && git commit -m "Add tests for the rule engine"
```
**Commit 2:** `Add RuleEngine with rule ownership and event-time evaluation`
```bash
take src/main/java/traffic/engine/Event.java \
     src/main/java/traffic/engine/RuleEngine.java
git add -A && git commit -m "Add RuleEngine with rule ownership and event-time evaluation"
```
**What the reviewer should look for:**
* Explain rule ownership in your own words. What problem does it solve?
* Why is a rule either data-driven or time-driven but never both?
* What does 'level-triggered' mean here, and why are the commands safe to repeat?

### Stage 6: Concurrent agent, replay and demo  (`feature/concurrent-agent`, Person B)

Branch from `feature/rule-engine`. After the last commit, all tests pass (216 tests in total at this point).

**Commit 1:** `Add tests for the agent, scenario replay, determinism and the demo`
```bash
take src/test/java/traffic/AgentTest.java \
     src/test/java/traffic/ScenarioReplayerTest.java \
     src/test/java/traffic/DemoDeterminismTest.java \
     src/test/java/traffic/MainSmokeTest.java
git add -A && git commit -m "Add tests for the agent, scenario replay, determinism and the demo"
```
**Commit 2:** `Add zone workers and the concurrent Agent`
```bash
take src/main/java/traffic/engine/EventHandler.java \
     src/main/java/traffic/engine/ZoneAgentWorker.java \
     src/main/java/traffic/engine/Agent.java
git add -A && git commit -m "Add zone workers and the concurrent Agent"
```
**Commit 3:** `Add scenario replayer, demo scenario and Main`
```bash
take src/main/java/traffic/engine/ScenarioReplayer.java \
     src/main/java/traffic/engine/Main.java \
     scenarios/demo.csv
git add -A && git commit -m "Add scenario replayer, demo scenario and Main"
```
**What the reviewer should look for:**
* Walk through `pending` / `awaitIdle`: why can a wake-up not be lost?
* What happens to a worker when handling an event throws? When it throws an `AssertionError`?
* Why does the replayer wait for the agent to go idle between instants?

### Stage 7: documentation  (`docs/report-and-diagrams`, both)

Branch from `feature/concurrent-agent`. One commit per document, by the person who owns it:

```bash
take docs/report.md && git add -A && git commit -m "Add design report with concept mapping and proofs"
take docs/uml.md && git add -A && git commit -m "Add UML class and sequence diagrams"
take docs/rules.md && git add -A && git commit -m "Add language reference and the 11 rules"
take docs/bug-log.md docs/git-workflow.md docs/viva-prep.md docs/assignment2.md && git add -A && git commit -m "Add bug log, workflow guide, viva notes and Assignment 2 notes"
```
Read each document against the code before you commit it. If something is wrong or unclear, fix it: the documents are yours.

## 5. Bug-fix branches (the "bug fix sprint")

The four bugs in `docs/bug-log.md` are fixed in the finished code. To have a genuine record that *you* reproduced and localized them, do this for each bug
on its own branch (e.g. `bugfix/tick-before-readings`, `bugfix/cross-zone-double-firing`, `bugfix/race-test-too-weak`, `bugfix/worker-dies-on-assertion`):

1. Branch from `docs/report-and-diagrams`. Make the edit from the "Reproduce it yourself" table in the bug log. Run the tests. **Watch them fail.**
2. Copy the failing output into the bug log under that bug (it is *your* evidence), together with a sentence on how you found the faulty line (stack trace, `--verbose` log, `assert checkRep()`).
3. `git restore src/` to undo the edit (the fix is the code you already have). Run the tests again; they pass.
4. Commit only the bug-log change: `git commit -m "Document reproduction and fix of bug N: <title>"`.
5. Also look for **one bug of your own** while using the system (change a rule, break a scenario line, ...) and add it to the log. The best entries are surprises.

## 6. Pushing, pull requests and reviews (the end)

```bash
git push -u origin --all          # every branch you have not pushed yet
git log --oneline --graph --all   # check what you are about to show
```

On GitHub, open one pull request per branch, **in order**:

| PR | From | Into |
|---|---|---|
| 1 | `feature/model-dtos` | `main` |
| 2 | `feature/road-network-and-routing` | `feature/model-dtos` |
| 3 | `feature/intersection-adt` | `feature/road-network-and-routing` |
| 4 | `feature/grammar-and-ast` | `feature/intersection-adt` |
| 5 | `feature/rule-engine` | `feature/grammar-and-ast` |
| 6 | `feature/concurrent-agent` | `feature/rule-engine` |
| 7 | `docs/report-and-diagrams` | `feature/concurrent-agent` |

(Bug-fix branches: base each on the docs branch or on `main` once the docs PR is merged.)

**Reviewing (the person who did not write the stage):**
* Open *Files changed*, read the code, and run the branch locally (`git fetch && git switch <branch> && mvn test`).
* Write **at least two inline comments** on specific lines (a question, a risk, or a suggestion) and one **summary comment** with your verdict.
  Use the "what the reviewer should look for" lists above. Good comments ask *why* ("why copy before validating?"), point to a possible bug
  ("what happens if `n` is Integer.MAX_VALUE here?") or suggest a clearer name or comment.
* Choose *Approve* or *Request changes*. If you request changes, the author replies in the thread and pushes a follow-up commit; then you approve.

**Merging:** merge PR 1 first (use *Create a merge commit* so the atomic commits stay visible), delete the branch, then the next PR is retargeted
to `main` automatically by GitHub; merge it, and so on. If GitHub reports a conflict, stop and ask for help; do not force-push.

## 7. Final checklist

```text
[ ] git switch main && git pull && mvn test          -> all green on main
[ ] mvn -q compile exec:exec                          -> the demo prints 11 rules, a command log, and no "never fired"
[ ] README renders on GitHub; the Mermaid diagrams in docs/uml.md render
[ ] every PR is merged and has >= 2 inline review comments and a summary from the other person
[ ] docs/bug-log.md contains YOUR pasted failing output for each bug, plus one bug of your own
[ ] both of you have commits on main's history, under your own names
[ ] tag the release: git tag -a v1.0 -m "Semester project submission" && git push origin v1.0
[ ] submit the repository link (and whatever else the instructions ask for: report as PDF, slides, ...)
```
