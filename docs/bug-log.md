# Bug log and reproduction evidence

The [supplied baseline transcript](evidence/baseline-tests.txt) records a 216-test baseline, four deliberate mutations, and a restored clean run. These are historical mutation reproductions. They establish what the tests detected when the code was deliberately changed. The original discovery dates, test-first chronology and any unrecorded runs are unverified. The supplied transcript is preserved as local evidence.

## Historical mutation reproductions

### 1. Event ordering

The historical mutation removed readings-before-ticks sorting from `ScenarioReplayer.parse`. A tick evaluated silence before the corresponding reading. Current replay sorts events and waits for readings before ticks.

Exact selected terminal lines follow. The baseline transcript has the full recorded output for this run.

```text
[ERROR] traffic.DemoDeterminismTest.sensorLostFiresOnlyWhileB2IsReallySilent -- Time elapsed: 1.437 s <<< FAILURE!
[ERROR] Tests run: 11, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.173 s <<< FAILURE! -- in traffic.ScenarioReplayerTest
[ERROR] traffic.ScenarioReplayerTest.withinOneInstantReadingsComeBeforeTicks -- Time elapsed: 0.013 s <<< FAILURE!
[ERROR]   DemoDeterminismTest.sensorLostFiresOnlyWhileB2IsReallySilent:68 B2 is silent only from 07:03 to 07:05, so it is marked degraded exactly once: [2026-12-05 06:59:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:00:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:01:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:02:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:03:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:07:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:08:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:09:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:10:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:11:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 07:12:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 23:30:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 23:31:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-05 23:32:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-06 05:10:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing), 2026-12-06 05:11:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing)] ==> expected: <1> but was: <16>
[ERROR]   ScenarioReplayerTest.withinOneInstantReadingsComeBeforeTicks:41 expected: <true> but was: <false>
[ERROR] Tests run: 216, Failures: 2, Errors: 0, Skipped: 0
```

### 2. Duplicate cross-zone evaluation

The historical mutation removed the owner-zone predicate from the old `RuleEngine.onReading`. It exposed duplicate evaluations and disagreement between execution modes. The old owner-only test name belongs to that version. Current time-driven rules run on their owning zone, and data-driven rules can react to either dependency. Current replay barriers and per-rule firing bookkeeping address the shipped scenario, with limits described below.

Exact selected terminal lines follow. The baseline transcript has the full recorded output for this run.

```text
[ERROR] traffic.DemoDeterminismTest.concurrentRunEqualsSequentialRun -- Time elapsed: 0.575 s <<< FAILURE!
[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.395 s <<< FAILURE! -- in traffic.MainSmokeTest
[ERROR] traffic.MainSmokeTest.sequentialModeGivesTheSameRuleSummary -- Time elapsed: 0.114 s <<< FAILURE!
[ERROR] Tests run: 14, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.167 s <<< FAILURE! -- in traffic.RuleEngineTest
[ERROR] traffic.RuleEngineTest.crossZoneRuleIsEvaluatedOnlyByItsOwnerZone -- Time elapsed: 0.020 s <<< FAILURE!
[ERROR]   MainSmokeTest.sequentialModeGivesTheSameRuleSummary:41 expected: <
[ERROR]   RuleEngineTest.crossZoneRuleIsEvaluatedOnlyByItsOwnerZone:88 B1's reading belongs to zone B, which does not own Spillover ==> expected: <1> but was: <2>
[ERROR] Tests run: 216, Failures: 3, Errors: 0, Skipped: 0
```

### 3. Removed synchronization

The historical mutation removed `synchronized` from `Intersection.extendGreen`. The stress test observed drift in this run, and the structural test detected the missing modifier. The current structural test covers all public instance methods. Stress outcomes depend on scheduling.

Exact selected terminal lines follow. The baseline transcript has the full recorded output for this run.

```text
[ERROR] traffic.IntersectionTest.concurrentGreenChangesAreNeverLost -- Time elapsed: 1.197 s <<< FAILURE!
[ERROR] traffic.IntersectionTest.everyPublicMethodIsSynchronizedExceptTheFinalIdAccessor -- Time elapsed: 0.009 s <<< FAILURE!
[ERROR] Failures:
[ERROR]   IntersectionTest.concurrentGreenChangesAreNeverLost:322 green time drifted: an update was lost, so the methods are not atomic ==> expected: <50> but was: <10>
[ERROR]   IntersectionTest.everyPublicMethodIsSynchronizedExceptTheFinalIdAccessor:283 extendGreen must be synchronized ==> expected: <true> but was: <false>
[ERROR] Tests run: 216, Failures: 2, Errors: 0, Skipped: 0
```

### 4. Missing AssertionError handling

The historical mutation narrowed the catch in `ZoneAgentWorker.run` to `RuntimeException`. The injected `AssertionError` could stop the worker, stranding queued work. The current worker reports runtime exceptions and assertion errors and completes delivery accounting. The injected error in this historical test is separate from the actual invariant probe below.

Exact selected terminal lines follow. The baseline transcript has the full recorded output for this run.

```text
[ERROR] traffic.AgentTest.anInvariantViolationIsReportedAndDoesNotKillTheWorkerOrHangTheAgent -- Time elapsed: 10.04 s <<< FAILURE!
[ERROR] Failures:
[ERROR]   AgentTest.anInvariantViolationIsReportedAndDoesNotKillTheWorkerOrHangTheAgent:125 execution timed out after 10000 ms
[ERROR] Tests run: 216, Failures: 1, Errors: 0, Skipped: 0
```

## Earlier runtime regressions

The earlier runtime regression notes record the following failure summary. The complete terminal session for that run is unavailable in the supplied baseline transcript. The current results are captured in [current-tests.txt](evidence/current-tests.txt).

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

**Fix.** Validate and resolve the zone before incrementing. Submission, startup and the shutdown state transition share the Agent monitor, so lifecycle checks, accounting and insertion cannot interleave with that transition.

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

## ADT and DSL regressions now covered

These fixes are present in the reviewed source. The current clean suite verifies the regression tests listed below. The supplied 216-test transcript predates these changes and does not supply their earlier failing terminal runs.

| Confirmed defect or contract mismatch | Resolution and current regression |
|---|---|
| `Intersection.id()` and `SystemGrid.network()` could return from invalid state without checking the invariant | Public boundary assertions now detect bad green duration or missing grid entries. `CoreAdtInvariantTest` corrupts only fresh local objects. Its journal check separately verifies rejection of a null entry inserted by reflection. |
| Blank road IDs or zone names could be accepted | `RoadNetwork` validates IDs and zone names. `CoreAdtInvariantTest.roadNetworkRejectsBlankIdentifiersAndZoneNames` checks blank and null inputs. |
| Lexer skipped an illegal character while leaving the rule executable | `PolicyParser` rejects affected rule spans. `PolicyParserTest` checks recovery on both sides and checks that trailing junk does not invalidate an already complete rule. The current recovery demo also exercises this behavior. |
| An out-of-range decimal could become infinity in a comparison | `Expr.Compare` requires a finite threshold. `PolicyParserTest.nonFiniteNumericThresholdIsRejected` uses a 400-digit literal. |
| Lane totals could overflow the `int` sum | `TelemetryRecord` rejects an unrepresentable total. `TelemetryRecordTest.totalQueueMustFitItsIntegerRepresentation` checks adjacent all-maximum-lane counts. |
| `GridContext` accepted invalid query arguments in some branches | It now checks null IDs, metrics and flags, and rejects a nonpositive count. `PolicyParserTest.gridContextRejectsNullAndInvalidValueArguments` covers the contract. |
| Null routing endpoints raised the unknown-ID exception | `RouteFinder` now raises `NullPointerException` for null endpoints. `RoadNetworkAndRouteTest.invalidArgumentsRejected` covers both endpoints. |

## Current assertion localization

In a scratch copy, the existing `CoreAdtInvariantTest.intersectionIdChecksTheInvariantUnderItsLock` received diagnostic output only. It constructs a fresh intersection, uses reflection to set `greenSeconds` to 9 and calls `id()`. The private `Intersection.checkRep()` returns false because the lower bound is 10. The stack trace points to the public `assert checkRep()` statement that throws the error.

```text
Maven test JVM: Intersection assertions enabled = true
java.lang.AssertionError
	at traffic.grid.Intersection.id(Intersection.java:120)
```

The test captures the error and passes. The demo entry point in the scratch copy also printed the assertion status of `Intersection` in the actual demo JVM. See the [assertion transcript](evidence/current-assertions.txt) and [testing guide](testing.md).
