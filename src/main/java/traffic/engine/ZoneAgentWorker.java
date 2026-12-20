package traffic.engine;

import java.util.concurrent.BlockingQueue;
import java.util.function.Consumer;

/**
 * A worker thread body that serves one zone of the city: it takes events from the zone's inbox one at a time and
 * hands them to an {@link EventHandler} (normally the {@link RuleEngine}). Several workers run at the same time, one per zone, and share the grid.
 *
 * <p>Failure isolation: if handling one event throws, the error is reported to {@code errorSink} and the worker carries
 * on with the next event, so one bad event cannot kill a zone. This includes {@link AssertionError}, i.e. a broken rep
 * invariant caught by {@code assert checkRep()}: it is a bug that must be reported loudly, but it must not kill the thread,
 * because a dead worker would leave its queue unserved and make {@link Agent#awaitIdle()} wait forever (bug 4 in docs/bug-log.md).
 *
 * <p>Termination: the worker stops when its thread is interrupted (see {@link Agent#close()}).
 */
public final class ZoneAgentWorker implements Runnable {
    private final String zone;
    private final BlockingQueue<Event> inbox;
    private final EventHandler handler;
    private final Consumer<String> errorSink;
    private final Runnable afterEvent;

    /**
     * Requires: all arguments are non-null. Effects: stores references to the supplied queue, handler and sinks; ownership stays with caller.
     *
     * @param zone       the zone's name (used in error messages)
     * @param inbox      the queue this worker takes events from
     * @param handler    what to do with each event, e.g. {@link EventHandler#forEngine}
     * @param errorSink  receives a message when an event could not be handled
     * @param afterEvent called exactly once after every event, whether it succeeded or failed
     * @throws NullPointerException if an argument is null
     */
    public ZoneAgentWorker(String zone, BlockingQueue<Event> inbox, EventHandler handler,
                           Consumer<String> errorSink, Runnable afterEvent) {
        this.zone = java.util.Objects.requireNonNull(zone, "zone");
        this.inbox = java.util.Objects.requireNonNull(inbox, "inbox");
        this.handler = java.util.Objects.requireNonNull(handler, "handler");
        this.errorSink = java.util.Objects.requireNonNull(errorSink, "errorSink");
        this.afterEvent = java.util.Objects.requireNonNull(afterEvent, "afterEvent");
    }

    /**
     * Consumes events until interrupted. Requires: run on a worker thread with a live inbox.
     * Effects: each taken event is handled once and {@code afterEvent} runs once; runtime failures and assertion errors are reported.
     * @throws RuntimeException if the error sink or completion callback throws
     */
    @Override
    public void run() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Event event = inbox.take();                       // blocks until an event arrives
                try {
                    handler.handle(event, zone);
                } catch (RuntimeException | AssertionError e) {
                    errorSink.accept(zone + ": could not handle " + event + ": " + e);
                } finally {
                    afterEvent.run();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();                   // restore the flag and exit the loop
        }
    }
}
