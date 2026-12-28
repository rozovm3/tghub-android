package org.telegram.tghub.sync;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Drives one engine, as {@code docs/engine.md} of the core asks: every command on one queue; what comes out is applied
 * and saved in one transaction; only then its tasks start. If saving fails nothing is sent, and the engine is made anew
 * from what is saved.
 */
public final class Host {

    /** The results of the core's C API. */
    public static final int OK = 0, INVALID = 1, TOO_LONG = 3, STATE = 4, TOO_YOUNG = 6, TOO_MANY_ATTEMPTS = 7, DAMAGED = 8, BROKEN = 9;
    /** The host is closed, or the engine could not be opened now. */
    public static final int CLOSED = -1;

    private static final int RANDOM = 8192;
    /** More are not passed while so many wait to be sent. */
    private static final int QUEUED = 2000;
    /** How the keys of the core's rows begin that say how far the records of a device have been read. */
    private static final int LOG = 'l';

    /** The core. */
    public interface Engine {
        int load(byte[] key, byte[] value);

        int call(long now, byte[] random, byte[] command, byte[][] output);

        void close();
    }

    /** Everything around it. All on the host's queue, but {@link #read} and {@link #route}. */
    public interface Client {
        /** Telegram's time, in milliseconds. */
        long now();

        /** An engine with all saved rows in it; null: it cannot be made now. {@link Lost}: it never can again. */
        Engine open() throws Exception;

        void begin();

        void commit();

        void rollback();

        void event(Output.Event event);

        void save(Output.Change change) throws Exception;

        byte[] row(byte[] key);

        /** After a transaction has succeeded. */
        void saved(long queued);

        /** The next that wait to be passed; empty: nothing. In a transaction. */
        List<Offer> offers();

        /** Exactly these bytes of a file, or null. On any thread. */
        byte[] read(Output.Task task);

        /** Null: there is no way to the server now. On any thread. */
        Http route();

        /** Whether the server has answered. On any thread. */
        void reached(boolean reached);

        /** The engine is about to look for everything that is new. */
        default void asksAnew() {
        }

        /**
         * What became of a call: {@code kind} as {@link Progress} has it, NONE if all is well; {@code all} as in
         * {@link Progress#answered}. Before the events that come of it.
         */
        default void heard(long timeout, boolean all, int kind, int detail) {
        }

        /** The rows are of no use any more: they have to go, and this device to be connected anew. */
        void lost();
    }

    public static final class Lost extends Exception {
    }

    /** Something to be passed to the engine, and what comes of it. */
    public interface Offer {
        byte[] command();

        /** In the same transaction. */
        void taken(int result);
    }

    public interface Result {
        void on(int result);
    }

    private final Client client;
    private final ScheduledThreadPoolExecutor queue;
    private final ExecutorService workers;
    private final SecureRandom random = new SecureRandom();

    // All of the following belongs to the queue
    private Engine engine;
    private boolean lost;
    private int failures;
    private boolean active;
    private boolean listening;
    private long queued;
    private boolean passing;
    private ScheduledFuture<?> timer;
    private final HashMap<Long, Http> requests = new HashMap<>();
    private int running;
    private byte[] asked;
    /** Another device is being connected, or this one. */
    private boolean pairing;
    /** What became of the call whose answer is being applied, until the client is told. */
    private Heard heard;

    private volatile boolean closed;

    public Host(Client client, String name) {
        this.client = client;
        queue = new ScheduledThreadPoolExecutor(1, task -> daemon(task, name));
        queue.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        queue.setRemoveOnCancelPolicy(true);
        workers = Executors.newCachedThreadPool(task -> daemon(task, name + "-io"));
    }

    private static Thread daemon(Runnable task, String name) {
        final Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    /** Runs on the queue, unless the host is closed. */
    public void post(Runnable task) {
        try {
            queue.execute(() -> {
                if (!closed) {
                    task.run();
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    /** The application is in use, or not; also when the network has changed, for that ends the pauses. */
    public void listen(boolean active) {
        post(() -> {
            this.active = active;
            listening = false;
            if (engine != null || open()) {
                startListening();
            }
        });
    }

    private void startListening() {
        if (!listening) {
            listening = true;
            client.asksAnew();
            perform(Command.listen(active), null);
        }
    }

    public void send(byte[] command, Result result) {
        post(() -> sendNow(command, result));
    }

    /** On the queue, not in a transaction: nothing comes in between. */
    public void sendNow(byte[] command, Result result) {
        if (engine == null && !open()) {
            if (result != null) {
                result.on(CLOSED);
            }
            return;
        }
        perform(command, result);
    }

    /** Something new waits to be passed. */
    public void pass() {
        post(this::startPassing);
    }

    /** The command whose events are being applied. In {@link Client#event}. */
    public byte[] asked() {
        return asked;
    }

    /** Whether nothing runs and nothing waits. On the queue. */
    public boolean idle() {
        return running == 0 && !passing;
    }

    /**
     * Ends everything and waits for it, at most some seconds: afterwards nothing is written any more. What was not
     * finished goes on from what is saved. Not from the queue itself.
     */
    public void close() {
        closed = true;
        queue.shutdown(); // what runs may finish, the rest is dropped
        workers.shutdownNow();
        synchronized (requests) {
            for (Http http : requests.values()) {
                http.cancel();
            }
            requests.clear();
        }
        boolean ended = false;
        try {
            ended = queue.awaitTermination(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (ended && engine != null) {
            engine.close();
            engine = null;
        }
    }

    // --- the queue ---

    private boolean open() {
        if (lost || closed) {
            return false;
        }
        try {
            engine = client.open();
        } catch (Lost e) {
            lose();
            return false;
        } catch (Exception | LinkageError e) {
            engine = null;
        }
        if (engine == null) {
            again();
            return false;
        }
        listening = false;
        return true;
    }

    private void lose() {
        lost = true;
        drop();
        client.lost();
    }

    private void drop() {
        pairing = false; // the engine keeps none
        if (engine != null) {
            engine.close();
            engine = null;
        }
        if (timer != null) {
            timer.cancel(false);
            timer = null;
        }
    }

    /** Later once more, from what is saved. */
    private void again() {
        drop();
        final long pause = Math.min(10_000L << Math.min(failures++, 6), 600_000L);
        schedule(() -> {
            if (engine == null && open()) {
                startListening();
                startPassing();
            }
        }, pause);
    }

    private ScheduledFuture<?> schedule(Runnable task, long delay) {
        try {
            return queue.schedule(() -> {
                if (!closed) {
                    task.run();
                }
            }, Math.max(0, delay), TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            return null;
        }
    }

    /** What one or several calls in one transaction have given. */
    private static final class Outcome {
        final List<Output.Task> tasks = new ArrayList<>();
        Long wake;
        boolean any;
        long queued;
    }

    /** One command in its own transaction. */
    private void perform(byte[] command, Result result) {
        final int[] code = {CLOSED};
        final Outcome outcome = new Outcome();
        if (inTransaction(() -> code[0] = call(command, outcome))) {
            finish(outcome);
        } else {
            code[0] = CLOSED;
        }
        if (result != null) {
            result.on(code[0]);
        }
        if (code[0] == BROKEN && engine != null) {
            again();
        } else if (code[0] == DAMAGED) {
            lose();
        }
    }

    private interface Work {
        void run() throws Exception;
    }

    private boolean inTransaction(Work work) {
        boolean begun = false;
        try {
            client.begin();
            begun = true;
            work.run();
            client.commit();
            return true;
        } catch (Exception e) {
            if (begun) {
                client.rollback();
            }
            again(); // nothing is saved, so nothing may be sent
            return false;
        }
    }

    private int call(byte[] command, Outcome outcome) throws Exception {
        final byte[] seed = new byte[RANDOM];
        random.nextBytes(seed);
        final byte[][] bytes = new byte[1][];
        asked = command;
        final int result = engine.call(client.now(), seed, command, bytes);
        if (result != OK) {
            tell(null);
            return result;
        }
        pairing = Command.beginsPairing(command) || pairing && !Command.stopsPairing(command);
        final Output output = Output.decode(bytes[0]);
        tell(output);
        for (Output.Event event : output.events) {
            if (event.kind == Output.Event.PAIRED || event.kind == Output.Event.PAIRING_FAILED || event.kind == Output.Event.STOPPED) {
                pairing = false;
            }
            client.event(event);
        }
        for (Output.Change change : output.changes) {
            client.save(change);
        }
        outcome.any = true;
        outcome.tasks.addAll(output.tasks);
        outcome.wake = output.wake;
        outcome.queued = output.queued;
        return OK;
    }

    private static final class Heard {
        final long timeout;
        final boolean pairing;
        final int kind, detail;

        Heard(long timeout, boolean pairing, int kind, int detail) {
            this.timeout = timeout;
            this.pairing = pairing;
            this.kind = kind;
            this.detail = detail;
        }
    }

    /** {@code output}: what the core says to the answer; null: nothing. */
    private void tell(Output output) {
        final Heard now = heard;
        heard = null;
        if (now == null) {
            return;
        }
        final boolean all = Progress.isNews(now.timeout) && output != null && waitsForNews(output);
        // Calls that wait for a device being connected look like the one that waits for news: such an answer proves nothing
        client.heard(all && now.pairing ? Progress.PLAIN : now.timeout, all && !now.pairing, now.kind, now.detail);
    }

    /** The core waits for news again and has read nothing just now. If it has, there may be more: it does not say. */
    private static boolean waitsForNews(Output output) {
        for (Output.Change change : output.changes) {
            if (change.key.length > 0 && change.key[0] == LOG) {
                return false;
            }
        }
        for (Output.Task task : output.tasks) {
            if (task.action == Output.Task.SEND && Progress.isNews(task.timeout)) {
                return true;
            }
        }
        return false;
    }

    /** What had to be saved is saved. */
    private void finish(Outcome outcome) {
        failures = 0;
        if (outcome.any) {
            queued = outcome.queued;
            for (Output.Task task : outcome.tasks) {
                start(task);
            }
            if (timer != null) {
                timer.cancel(false);
                timer = null;
            }
            if (outcome.wake != null) {
                timer = schedule(() -> perform(Command.tick(), null), Math.max(50, outcome.wake - client.now()));
            }
        }
        client.saved(queued);
        startPassing();
    }

    private void startPassing() {
        if (!passing && engine != null && queued <= QUEUED) {
            passing = true;
            post(this::passSome); // answers of the server come in between
        }
    }

    private void passSome() {
        passing = false;
        if (engine == null) {
            return;
        }
        final Outcome outcome = new Outcome();
        final boolean[] some = {false};
        final int[] bad = {OK};
        final boolean saved = inTransaction(() -> {
            for (Offer offer : client.offers()) {
                final byte[] command = offer.command();
                final int result = command == null ? INVALID : call(command, outcome);
                if (result == STATE || result == BROKEN || result == DAMAGED) {
                    bad[0] = result;
                    break; // it goes on waiting
                }
                offer.taken(result);
                some[0] = true;
            }
        });
        if (!saved) {
            return;
        }
        if (some[0]) {
            finish(outcome);
        }
        if (bad[0] == BROKEN) {
            again();
        } else if (bad[0] == DAMAGED) {
            lose();
        }
    }

    // --- tasks ---

    private void start(Output.Task task) {
        if (task.replaces != null) {
            final Http old;
            synchronized (requests) {
                old = requests.get(task.replaces);
            }
            if (old != null) {
                old.cancel();
            }
        }
        if (task.action == Output.Task.LOAD) {
            final ArrayList<byte[]> values = new ArrayList<>();
            for (byte[] key : task.keys) {
                values.add(client.row(key));
            }
            post(() -> answer(task.id, Cbor.encode(w -> {
                w.array(values.size());
                for (byte[] value : values) {
                    if (value == null) {
                        w.none();
                    } else {
                        w.bytes(value);
                    }
                }
            })));
            return;
        }
        running++;
        final Engine asked = engine;
        final boolean whilePairing = pairing; // it may be over when the answer comes
        try {
            workers.execute(() -> {
                byte[] result = null;
                final int[] heard = {-1, 0};
                try {
                    result = task.action == Output.Task.READ ? read(task) : exchange(task, heard);
                } catch (Exception ignored) {
                    // no answer is an answer
                }
                final byte[] answer = result;
                post(() -> {
                    running--;
                    if (engine == asked) {
                        this.heard = heard[0] < 0 ? null : new Heard(task.timeout, whilePairing, heard[0], heard[1]);
                        answer(task.id, answer);
                        this.heard = null;
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            running--;
        }
    }

    private void answer(long task, byte[] result) {
        if (engine != null) {
            perform(Command.answer(task, result), null);
        }
    }

    private byte[] read(Output.Task task) {
        final byte[] bytes = client.read(task);
        return bytes != null && bytes.length == task.length ? bytes : null;
    }

    /** {@code heard}: the kind of what went wrong and its detail; it stays as it is if nobody was asked. */
    private byte[] exchange(Output.Task task, int[] heard) throws Exception {
        final Http http = client.route();
        if (http == null) {
            heard[0] = Progress.OTHER;
            heard[1] = Progress.PROXY;
            return null;
        }
        synchronized (requests) {
            if (closed) {
                return null;
            }
            requests.put(task.id, http);
        }
        try {
            final byte[] answer = http.post("/v1", task.body, task.timeout * 1000);
            if (answer != null || !http.cancelled() && !closed) {
                client.reached(answer != null);
                heard[0] = http.kind();
                heard[1] = http.detail();
            }
            return answer;
        } finally {
            synchronized (requests) {
                requests.remove(task.id);
            }
        }
    }
}
