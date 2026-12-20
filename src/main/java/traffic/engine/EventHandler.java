package traffic.engine;

/**
 * What a zone worker does with each event it takes from its inbox. Separating this from the worker lets the worker's
 * failure handling be tested without a real engine, and lets the engine be swapped without touching the threading code.
 */
@FunctionalInterface
public interface EventHandler {

    /**
     * Handles one event. Implementations may run concurrently on different zone workers.
     * Requires: event and zone are non-null. Effects: defined by the handler; runtime exceptions and assertion errors are
     * reported by {@link ZoneAgentWorker} and do not escape its run loop.
     *
     * @param event the event; non-null
     * @param zone  the name of the zone whose worker is handling it; non-null
     * @throws NullPointerException if an argument is null
     */
    void handle(Event event, String zone);

    /**
     * The standard handler: readings go to {@link RuleEngine#onReading}, ticks to {@link RuleEngine#onTick(java.time.Instant, String)}
     * for the worker's own zone.
     * Requires: {@code engine} is non-null. Effects: returned callback delegates each event to the engine; it does not own the engine.
     *
     * @param engine the rule engine; non-null
     * @return a handler that drives {@code engine}
     * @throws NullPointerException if {@code engine} is null
     */
    static EventHandler forEngine(RuleEngine engine) {
        java.util.Objects.requireNonNull(engine, "engine");
        return (event, zone) -> {
            if (event instanceof Event.Reading r) {
                engine.onReading(r.record());
            } else if (event instanceof Event.Tick t) {
                engine.onTick(t.at(), zone);
            }
        };
    }
}
