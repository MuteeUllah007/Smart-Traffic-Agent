package traffic.engine;

import traffic.grid.RoadNetwork;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The concurrent runtime: one {@link ZoneAgentWorker} thread per zone, each fed by its own queue.
 *
 * <p>Routing: a reading goes to the queue of the zone its intersection belongs to; a tick is copied into every zone's
 * queue, and each worker handles its zone's time-driven rules (so each rule sees each tick exactly once). A reading may
 * trigger a data-driven rule owned by another zone when that reading is one of the rule's dependencies.
 * Within one zone events are handled in queue order. {@link ScenarioReplayer} uses an idle barrier between all
 * readings at an event time and ticks at that time, so a tick cannot overtake another zone's same-time reading.
 * Different zones continue to handle their queues in parallel.
 *
 * <p><b>Concurrency design.</b>
 * <ul>
 *   <li><i>Message passing:</i> producers and workers communicate only through {@link LinkedBlockingQueue}s, which are
 *       thread-safe. Per-rule locks serialize a cross-zone rule reached by workers in more than one zone.</li>
 *   <li><i>Shared memory:</i> workers share the grid, whose thread-safety is argued in {@code Intersection} and
 *       {@code SystemGrid}. A cross-zone rule (one that reads A1 and B1) can be triggered by two workers at once, and
 *       both may act on the same intersection; each command is atomic under the intersection lock, but conflicting
 *       commands need not commute and their final result can depend on execution order.</li>
 *   <li><i>Idle detection:</i> {@code pending} counts accepted, unfinished worker deliveries. Submission and shutdown
 *       are serialized; shutdown cancels queued deliveries and decrements their count, while in-flight deliveries
 *       finish before workers terminate.
 *       {@link #awaitIdle()} waits on a condition; the lock is held while checking and waiting, and the last worker
 *       signals while holding the same lock, so no wake-up can be missed.</li>
 * </ul>
 */
public final class Agent implements AutoCloseable {
    private final RoadNetwork network;
    private final EventHandler handler;
    private final Map<String, BlockingQueue<Event>> queues = new TreeMap<>();   // built in constructor, never changed
    private final List<Thread> threads = new ArrayList<>();
    private final AtomicInteger pending = new AtomicInteger();
    private final ReentrantLock idleLock = new ReentrantLock();
    private final Condition idle = idleLock.newCondition();
    private final List<String> errors = new CopyOnWriteArrayList<>();
    private boolean started;
    private boolean closed;

    /**
     * Requires: both arguments are non-null and the network has at least one zone.
     * Effects: an agent with a queue per zone, not yet started.
     *
     * @param network the roads and zones
     * @param engine  the shared rule engine
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if the network has no zones
     */
    public Agent(RoadNetwork network, RuleEngine engine) {
        this(network, EventHandler.forEngine(engine));
    }

    /**
     * Creates an agent using a custom callback. Requires: both arguments are non-null and the network has at least one zone.
     * Effects: stores the network and handler and creates one empty inbox per zone; workers remain unstarted.
     *
     * @param network the roads and zones
     * @param handler what each worker does with an event
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if the network has no zones
     */
    public Agent(RoadNetwork network, EventHandler handler) {
        this.network = Objects.requireNonNull(network, "network");
        this.handler = Objects.requireNonNull(handler, "handler");
        if (network.zones().isEmpty()) {
            throw new IllegalArgumentException("network has no zones");
        }
        for (String zone : network.zones()) {
            queues.put(zone, new LinkedBlockingQueue<>());
        }
    }

    /**
     * Starts one worker thread per zone.
     * Requires: this agent has not been started or closed. Effects: creates and starts one worker per zone.
     *
     * @throws IllegalStateException if already started or closed
     */
    public synchronized void start() {
        if (started || closed) {
            throw new IllegalStateException("agent already started or closed");
        }
        started = true;
        for (Map.Entry<String, BlockingQueue<Event>> e : queues.entrySet()) {
            ZoneAgentWorker worker = new ZoneAgentWorker(e.getKey(), e.getValue(), handler, errors::add, this::eventDone);
            Thread t = new Thread(worker, "ZoneAgentWorker-" + e.getKey());
            threads.add(t);
            t.start();
        }
    }

    /**
     * Hands an event to its worker or workers. Requires: agent is started and open; reading id is in the network.
     * Effects: queues one delivery for a reading, or one delivery per zone for a tick; pending accounting includes each delivery.
     *
     * <p>Requires: the agent is started and not closed; a reading names an intersection of the network.
     *
     * @param event the event
     * @throws NullPointerException     if {@code event} is null
     * @throws IllegalStateException    if not started, or already closed
     * @throws IllegalArgumentException if a reading names an unknown intersection
     */
    public synchronized void submit(Event event) {
        Objects.requireNonNull(event, "event");
        if (!started || closed) {
            throw new IllegalStateException("agent is not running");
        }
        if (event instanceof Event.Reading r) {
            String zone = network.zoneOf(r.record().intersectionId()); // validate before accounting
            pending.incrementAndGet();
            queues.get(zone).add(event);
        } else {
            pending.addAndGet(queues.size());            // a tick goes to every zone
            for (BlockingQueue<Event> q : queues.values()) {
                q.add(event);
            }
        }
    }

    /**
     * Blocks until the pending-delivery count is observed at zero. Requires: none. Effects: does not alter the agent;
     * may block until workers finish. A submission racing after the zero observation is not included in this wait.
     *
     * @throws InterruptedException if the waiting thread is interrupted
     */
    public void awaitIdle() throws InterruptedException {
        idleLock.lock();
        try {
            while (pending.get() > 0) {
                idle.await();
            }
        } finally {
            idleLock.unlock();
        }
    }

    private void eventDone() {
        if (pending.decrementAndGet() == 0) {
            idleLock.lock();
            try {
                idle.signalAll();
            } finally {
                idleLock.unlock();
            }
        }
    }

    /** Requires: none. Effects: none; returns a detached immutable snapshot.
     * @return messages about events that could not be handled; empty if all went well
     */
    public List<String> errors() { return List.copyOf(errors); }

    /**
     * Stops accepting work, cancels queued deliveries, interrupts workers and waits for in-flight handlers to return.
     * Requires: caller is not one of this agent's worker threads.
     * A handler that ignores interruption can delay close; accepted queued work is always cancelled and accounted for.
     * Safe to call more than once from a non-worker thread. A worker callback must not close its own agent because close
     * waits for worker termination; this call is rejected before changing lifecycle state. Submission and shutdown
     * transitions are serialized on this agent.
     * Effects: marks this agent closed, cancels queued deliveries and waits for worker termination.
     *
     * @throws IllegalStateException if called by one of this agent's worker threads
     */
    @Override
    public void close() {
        List<Thread> workers;
        synchronized (this) {
            if (threads.contains(Thread.currentThread())) {
                throw new IllegalStateException("worker thread cannot close its agent");
            }
            if (!closed) {
                closed = true;
                // Queue removal races safely with take(): each delivery is either drained here or owned by a worker.
                for (BlockingQueue<Event> q : queues.values()) {
                    Event cancelled;
                    while ((cancelled = q.poll()) != null) eventDone();
                }
                for (Thread t : threads) t.interrupt();
            }
            workers = List.copyOf(threads);
        }
        // Workers may finish handlers that call lifecycle methods. Never hold the lifecycle monitor while joining.
        boolean interrupted = false;
        for (Thread t : workers) {
            while (t.isAlive()) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }
}
