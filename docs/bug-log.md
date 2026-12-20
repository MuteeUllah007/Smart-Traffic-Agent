# Bug log: reproduce, localize, resolve

Four non-trivial bugs were found while building and running the system. For each: the symptom, how to reproduce it, how it was
localized, the root cause, the fix, and the test that now guards against it. Every bug can be **re-created in minutes** (section
"Reproduce it yourself") by undoing its fix; running the tests then shows exactly the failure described.

Method used throughout: run the demo and read its log critically; write a failing test that captures the symptom *before*
changing code; use `assert checkRep()` (enabled with `-ea`) and stack traces to find the faulty method; fix; confirm the new test
passes and that **deliberately re-introducing the bug makes it fail again** (a "mutation" check).

| # | Bug | Found by | Class of bug |
|---|---|---|---|
| 1 | `SensorLost` marks a *working* sensor as silent | reading the demo log | ordering / concurrency |
| 2 | `Spillover` and `NightMode` fire twice, or on stale data | reading the demo log | concurrency (race / stale read) |
| 3 | The race test could not fail (removing the lock went unnoticed) | mutation testing | weak test |
| 4 | A broken invariant kills a worker thread and the demo hangs forever | seeded fault + `-ea` | robustness / failure isolation |

---

## Bug 1: `SensorLost` reports a working sensor as silent

**Symptom.** The first demo run marked B2 *degraded* at 07:00, 07:07 and 23:31, although B2 was sending readings at those times
(B2 is really silent only from 07:03 to 07:05). The log also differed from run to run.

**Reproduction.** `DemoDeterminismTest.sensorLostFiresOnlyWhileB2IsReallySilent` expected exactly 1 effective firing and saw 16;
`concurrentRunEqualsSequentialRun` failed because runs differed.

**Localization.** `Main --verbose` showed `SensorLost` firing on *every* clock tick. The rule is `silence(B2) > 30`, and silence is
`tick time - time of B2's last reading`. In `scenarios/demo.csv` the `TICK` line of each minute comes *before* that minute's readings, and
in the concurrent run the tick was handled by a different thread than B2's reading. So at 07:00 the tick was evaluated while B2's newest
*processed* reading was still the 06:59 one: 60 s of "silence" > 30. `assert checkRep()` never fired: every state was *valid*, only the
order of events was wrong (invariants cannot catch ordering bugs; tests and logs do).

**Root cause.** Nothing guaranteed that a tick at time T is processed after the readings at time T.

**Fix.** `ScenarioReplayer.parse` keeps readings before ticks, and `ScenarioReplayer.replay` now waits for the workers after each
same-time reading before submitting the next reading or any tick. The global idle barrier matters because per-zone FIFO order does not
order work across zones.

**Regression tests.** `ScenarioReplayerTest.withinOneInstantReadingsComeBeforeTicks`, `DemoDeterminismTest` (both tests).

## Bug 2: a cross-zone rule fires twice, or on stale data

**Symptom.** `Spillover` (`queue(A1) > 25 and queue(B1) < 10`) was logged **twice** at 07:01 and also at 07:02, when A1's queue was 25,
which is *not* above 25. `NightMode` fired twice per instant. The count changed between runs.

**Reproduction.** `RuleEngineTest.crossZoneRuleIsEvaluatedOnlyByItsOwnerZone` and
`timeAndDataConditionsAreCheckedOnTicksNotOnReadings`, plus `DemoDeterminismTest.concurrentRunEqualsSequentialRun`.

**Localization.** Printing each firing with its triggering reading showed two triggers per instant: the engine re-evaluated a rule whenever a
reading arrived for *any* intersection it reads, and `Spillover` reads A1 (zone A) and B1 (zone B). B1's reading is handled by zone B's thread,
which read A1's newest value *as processed so far*: the previous instant's 26, hence the false firing at 07:02. `NightMode` combines a time window
with `queue(B3)`, so it was triggered both by the tick and by B3's reading in the same instant.

**Root cause.** Several threads evaluated the same rule concurrently, on views of the other zone that could be one instant stale.

**Fix.** Time-driven rules remain owned by one zone. Data-driven rules now re-evaluate when any referenced intersection changes, including
non-owner zones, under a per-rule lock. A non-owner firing is suppressed if the rule already fired from its owner zone at the same event timestamp.
Scenario replay serializes same-time readings with idle barriers, so replay keeps a stable cross-zone prefix. Direct concurrent producers
still see processed-so-far snapshots and may race; the engine does not claim globally deterministic command ordering for them.

**Regression tests.** The two `RuleEngineTest` tests above, `RuleEngineTest.ruleOwnershipFollowsTheHomeIntersection`,
`DemoDeterminismTest` (concurrent log equals sequential log, 40 runs), `MainSmokeTest.sequentialModeGivesTheSameRuleSummary`.

## Bug 3: the race test could not fail

**Symptom.** None, which is the problem. To check that the tests would notice a race, `synchronized` was deleted from
`Intersection.extendGreen` ("mutation testing"). **All tests still passed.**

**Localization.** The test started 6 threads that each added 1 second ten times. Starting a thread takes far longer than ten additions, so each
thread finished before the next began: no interleaving ever happened, so no lost update could occur. A test that cannot fail proves nothing.

**Root cause.** Too little contention in the test.

**Fix.**
1. `IntersectionTest.concurrentGreenChangesAreNeverLost`: 6 threads each do 200 000 x (extend 1 s, shorten 1 s) on an intersection starting mid-range.
   Any interleaving of *atomic* operations nets to zero and stays far from the limits, so the final value must equal the start; a lost update makes it drift.
2. Because a stress test can only catch a lost lock *probabilistically* (measured on this machine: a lone unsynchronized `shortenGreen` was caught in
   2 of 5 runs at 200 000 iterations and 3 of 5 at 600 000), a deterministic **structural test** was added:
   `everyPublicMethodIsSynchronizedExceptTheFinalIdAccessor` (and the same for `EventJournal`). It mirrors the written thread-safety argument and fails every time.
3. The journal test's load had to be reduced: `assert checkRep()` in `EventJournal` is O(n) per append, so 160 000 appends took about a minute.

**Verification.** After the fix every mutation of the locking is caught (see the table in `report.md`, section 6).

## Bug 4: a broken invariant kills a worker and the demo hangs

**Symptom.** To see how the system reacts when an invariant *is* broken, the green-time clamp in `Intersection.extendGreen` was deliberately removed
(a "seeded fault") and the demo was run with assertions on (`-ea`) on a scenario with a long jam at A1. Output:

```
Exception in thread "ZoneAgentWorker-ZoneA" java.lang.AssertionError
        at traffic.grid.Intersection.extendGreen(Intersection.java:160)
        at traffic.grid.SystemGrid.apply(SystemGrid.java:157)
        at traffic.engine.RuleEngine.fire(RuleEngine.java:159)
        at traffic.engine.RuleEngine.onReading(RuleEngine.java:114)
        at traffic.engine.ZoneAgentWorker.run(ZoneAgentWorker.java:48)
```
and then **nothing**: the program never finished (killed by `timeout`, exit code 124).

**Localization with the runtime assertion.** The `AssertionError` pinpoints the faulty method immediately: it comes from the `assert checkRep()` at the *end*
of `Intersection.extendGreen`, i.e. that method left the object in a state that violates the representation invariant (green above 90 s). Reading the method
shows the missing `Math.min(..., MAX_GREEN)`. The hang has a second cause, in the *shipped* code: `ZoneAgentWorker` caught only `RuntimeException`;
`AssertionError` is an `Error`, so it killed the worker thread. The events still in ZoneA's queue were never processed, `pending` never reached 0, and
`Agent.awaitIdle()` waited forever.

**Root cause.** The worker's failure isolation did not cover invariant violations.

**Fix.** Workers catch `RuntimeException | AssertionError`, report the event to the agent's error list and carry on. `Main` prints every worker error and exits with
code 1. A small `EventHandler` interface was introduced between the worker and the engine so that this failure path can be tested without a real fault.

**Regression test.** `AgentTest.anInvariantViolationIsReportedAndDoesNotKillTheWorkerOrHangTheAgent` (injects an `AssertionError`; the run must finish and still
handle the events after the failing one).

---

## Reproduce it yourself

Do this on a scratch branch (`git switch -c scratch/repro`), run `mvn test` (or `scripts/dev-build.sh test`), copy the failing output into this log, then
`git restore .` to undo the edit. Reproducing the bug yourself and pasting your own terminal output is the evidence the bug-fix sprint asks for.

| Bug | Edit to undo the fix | Tests that fail |
|---|---|---|
| 1 | In `ScenarioReplayer.parse`, delete the `events.sort(...)` line | `ScenarioReplayerTest.withinOneInstantReadingsComeBeforeTicks`, `DemoDeterminismTest.sensorLostFiresOnlyWhileB2IsReallySilent` |
| 2 (historical) | In the former `RuleEngine.onReading` owner-zone filter, delete `ownerZones.get(i).equals(readingZone) && ` | Historical tests named in the original entry. This mutation predates the cross-zone dependency fix below; do not use it as a current reproduction instruction. Current regression: `RuntimeConcurrencyRegressionTest.aRuleDependingOnBothZonesIsRecheckedWhenEitherDependencyChanges`. |
| 3 | In `Intersection`, delete `synchronized` from `extendGreen` | `IntersectionTest.everyPublicMethodIsSynchronized...` (always) and `concurrentGreenChangesAreNeverLost` (usually) |

## Runtime concurrency regressions (this task)

The new `RuntimeConcurrencyRegressionTest` was first run against the old implementation. The exact failure summary was:

```text
Tests run: 5, Failures: 3, Errors: 0, Skipped: 0
RuntimeConcurrencyRegressionTest.closeAccountsForQueuedEventsAndAwaitIdleReturns: execution timed out after 1000 ms
RuntimeConcurrencyRegressionTest.invalidReadingDoesNotPoisonAwaitIdleOrPreventLaterValidWork: execution timed out after 2000 ms
RuntimeConcurrencyRegressionTest.aRuleDependingOnBothZonesIsRecheckedWhenEitherDependencyChanges: expected: <1> but was: <0>
```

After the fixes, the first focused GREEN run reported:

```text
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

### Invalid submission leaks the idle count

**Symptom.** An unknown intersection throws from `RoadNetwork.zoneOf()` after `Agent.submit()` has incremented `pending`. Later valid work
finishes, but `awaitIdle()` still waits for the count belonging to the rejected reading.

**Reproduction.** `RuntimeConcurrencyRegressionTest.invalidReadingDoesNotPoisonAwaitIdleOrPreventLaterValidWork` submits `Z9`, then valid
`A1` work, and awaits with a two-second bound. RED was `execution timed out after 2000 ms` at `Agent.awaitIdle`.

**Root cause.** Validation occurred after `pending.incrementAndGet()`.

**Fix.** Validate and resolve the zone before incrementing. `submit`, `start`, and `close` are synchronized on the agent so lifecycle checks,
accounting, and queue insertion cannot interleave with shutdown.

**GREEN evidence.** The same test passed in the focused suite (`Failures: 0`, `BUILD SUCCESS`).

### Shutdown leaves queued work counted

**Symptom.** `close()` interrupted workers but did not remove or account for events left in their queues. `awaitIdle()` could wait forever.

**Reproduction.** `RuntimeConcurrencyRegressionTest.closeAccountsForQueuedEventsAndAwaitIdleReturns` uses latches to hold one in-flight event,
queues another, closes the agent, then bounds `awaitIdle()` to one second. RED was `execution timed out after 1000 ms` at `Agent.awaitIdle`.

**Root cause.** Shutdown stopped workers without decrementing the pending count for queued events, and the old two-second join did not define
completion of in-flight work.

**Fix.** Shutdown is serialized with submission. It drains queued deliveries and accounts each as cancelled, interrupts workers, and waits
for in-flight handlers to return. Submissions after shutdown are rejected. A custom handler that ignores interruption can still delay close.

**GREEN evidence.** The bounded shutdown test and a 40-iteration barrier race among `start`, `submit`, and `close` pass in the focused suite.

### Close held the lifecycle monitor while joining workers

**Symptom.** `Agent.close()` was a synchronized method and joined workers while holding the Agent monitor. A worker handler that tried a lifecycle call while responding to interruption could block on that monitor while close waited for the worker.

**Reproduction.** `RuntimeConcurrencyRegressionTest.closeDoesNotHoldLifecycleMonitorWhileWaitingForWorkers` checks the public method's synchronization contract. Before the fix, the exact failure was `close must release the lifecycle monitor before joining workers ==> expected: <false> but was: <true>`.

**Fix.** `close()` now serializes the closed-state transition, queue draining and worker interruption in a synchronized block, snapshots the workers, then releases the monitor before joining them. Repeated concurrent calls still join the same worker snapshot.

**GREEN evidence.** The focused close-monitor and cross-zone overlap tests passed: `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`.

**Worker-callback restriction.** A worker callback cannot call `Agent.close()`: it would join itself, and callbacks closing from both zones
could wait for each other. `close()` now detects a calling worker under the lifecycle monitor and throws `IllegalStateException` before
changing the lifecycle state. `RuntimeConcurrencyRegressionTest.workerCallbackCannotCloseItsOwnAgent` verifies the rejection and that
subsequent work is still accepted before an external close.

### Data-driven rule misses a non-owner dependency change

**Symptom.** A rule reading A1 and B1 is owned by ZoneA. If A1 is read while the condition is false and B1's later reading makes it true,
the old owner-zone filter skips the B1-triggered evaluation.

**Reproduction.** `RuntimeConcurrencyRegressionTest.aRuleDependingOnBothZonesIsRecheckedWhenEitherDependencyChanges` submits qualifying A1
then B1 readings. RED was `expected: <1> but was: <0>` for the resulting journal entry count.

**Root cause.** `RuleEngine.onReading()` required both a matching dependency and that the reading zone equal the rule's owner zone.

**Fix.** Data-driven rules re-evaluate for any referenced reading. A per-rule lock prevents simultaneous evaluation. A second successful
cross-zone evaluation after an owner-zone success at the same event timestamp is suppressed; repeated owner-zone readings remain separate
evaluations, including for-N readings.

**GREEN evidence.** The cross-zone test passed in the focused suite, and the existing 40-run default-demo comparison passed after ordered
replay barriers were added.

The pre-existing `RuleEngineTest.crossZoneRuleIsEvaluatedOnlyByItsOwnerZone` encoded the faulty behavior. The first full suite after the
implementation reported `expected: <1> but was: <2>` for a later B1 dependency change. It was updated to assert the newly required
cross-zone re-evaluation, not weakened: the owner-zone event fires once, and a distinct later B1 event fires once more.

### Event-time ordering and command-order limits

**Finding.** A per-zone FIFO does not establish a global barrier: a tick in ZoneA can be dequeued while ZoneB is still handling a reading
from the same event time. `ScenarioReplayer` now waits for idle after each same-time reading and then submits ticks. This gives replay an
ordered global prefix and keeps the 40-run default demo comparison passing. Direct concurrent `Agent.submit()` calls intentionally have no
global snapshot barrier; a multi-zone condition sees each intersection's newest processed value, which can form a mixed prefix.

**Command-order evidence.** `RuntimeConcurrencyRegressionTest.clampedGreenExtensionsAndShorteningsAreNotCommutative` shows the same valid
operations from 80 seconds produce 60 seconds when extend-then-shorten is applied and 80 seconds when shorten-then-extend is applied.
Intersection synchronization makes each operation atomic; it does not make them commute. General deterministic resolution for arbitrary
conflicting rules would need a broader event-time command scheduler and is not claimed here.
| 4 | In `ZoneAgentWorker.run`, change `catch (RuntimeException \| AssertionError e)` to `catch (RuntimeException e)` | `AgentTest.anInvariantViolation...` (fails by timeout) |

To see bug 4 with your own eyes: remove the `Math.min(...)` clamp from `extendGreen`, create a scenario with 12 minutes of a queue of 30 at A1, and run the
demo with `java -ea`. Then restore the clamp.

*Add your own bugs below as you find them while working. The best entries come from things that surprise you.*
