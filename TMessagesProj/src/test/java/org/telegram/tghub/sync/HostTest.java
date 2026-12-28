package org.telegram.tghub.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * What the host makes of the answers for "Последняя синхронизация" and "Последняя ошибка" (spec docs/spec/sync-clients.md,
 * "Состояние и диагностика"): a core that says what the test wants, and a server that answers each call when the test wants.
 */
public class HostTest implements Host.Client {

    private static final int PLAIN = 60, NEWS = 110, LARGE = 300;
    private static final int NO_EVENT = -1;

    private final Progress progress = new Progress();
    private final Host host = new Host(this, "test");
    private final ServerSocket server;

    /** What the core says to each call, in this order; and with what status the server answers each task. */
    private final BlockingQueue<byte[]> outputs = new LinkedBlockingQueue<>();
    private final ConcurrentHashMap<Integer, BlockingQueue<Integer>> statuses = new ConcurrentHashMap<>();
    private volatile int now = 100, saves, tasks;

    public HostTest() throws IOException {
        server = new ServerSocket(0, 5, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        final Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    final Socket socket = server.accept();
                    final Thread one = new Thread(() -> serve(socket));
                    one.setDaemon(true);
                    one.start();
                } catch (IOException e) {
                    return;
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    @After
    public void close() throws IOException {
        host.close();
        server.close();
    }

    private BlockingQueue<Integer> status(int task) {
        return statuses.computeIfAbsent(task, id -> new LinkedBlockingQueue<>());
    }

    private void serve(Socket socket) {
        try (Socket open = socket) {
            final InputStream in = open.getInputStream();
            final StringBuilder head = new StringBuilder();
            while (head.indexOf("\r\n\r\n") < 0) {
                head.append((char) in.read());
            }
            final int status = status(in.read()).take();
            open.getOutputStream().write(("HTTP/1.1 " + status + " X\r\nContent-Length: 1\r\n\r\nx").getBytes(StandardCharsets.ISO_8859_1));
        } catch (IOException | InterruptedException ignored) {
        }
    }

    // --- the core ---

    private final Host.Engine core = new Host.Engine() {
        @Override
        public int load(byte[] key, byte[] value) {
            return Host.OK;
        }

        @Override
        public int call(long now, byte[] random, byte[] command, byte[][] output) {
            final byte[] next = outputs.poll();
            output[0] = next != null ? next : says(NO_EVENT, false);
            return Host.OK;
        }

        @Override
        public void close() {
        }
    };

    /** The calls it makes have the numbers that follow. {@code read}: it has read records of a device. */
    private byte[] says(int event, boolean read, int... timeouts) {
        final int first = tasks;
        tasks += timeouts.length;
        return Cbor.encode(w -> {
            w.array(5).array(event == NO_EVENT ? 0 : 1);
            if (event != NO_EVENT) {
                w.array(2).uint(event);
                if (event == Output.Event.PAIRING_FAILED) {
                    w.uint(0);
                } else {
                    w.array(0);
                }
            }
            w.array(1).array(3).bytes(new byte[]{(byte) (read ? 'l' : 'm'), 1}).bytes(new byte[]{1}).uint(0);
            w.array(timeouts.length);
            for (int i = 0; i < timeouts.length; i++) {
                w.array(3).uint(first + i + 1).none().array(2).uint(0).array(2).bytes(new byte[]{(byte) (first + i + 1)}).uint(timeouts[i]);
            }
            w.none().uint(0);
        });
    }

    // --- the client ---

    @Override
    public long now() {
        return now * 1000L;
    }

    @Override
    public Host.Engine open() {
        return core;
    }

    @Override
    public void begin() {
    }

    @Override
    public void commit() {
    }

    @Override
    public void rollback() {
    }

    @Override
    public void event(Output.Event event) {
        if (event.kind == Output.Event.SYNCED) {
            progress.synced();
        }
    }

    @Override
    public void save(Output.Change change) {
    }

    @Override
    public byte[] row(byte[] key) {
        return null;
    }

    @Override
    public void saved(long queued) {
        progress.saved(queued, now);
        saves++;
    }

    @Override
    public List<Host.Offer> offers() {
        return Collections.emptyList();
    }

    @Override
    public byte[] read(Output.Task task) {
        return null;
    }

    @Override
    public Http route() {
        return new Http(Http.Address.parse("127.0.0.1:" + server.getLocalPort()), null);
    }

    @Override
    public void reached(boolean reached) {
    }

    @Override
    public void asksAnew() {
        progress.asksAnew();
    }

    @Override
    public void heard(long timeout, boolean all, int kind, int detail) {
        if (kind == Progress.NONE) {
            progress.answered(timeout, all, now);
        } else {
            progress.failed(timeout, kind, detail, now);
        }
    }

    @Override
    public void lost() {
    }

    // --- the tests ---

    private interface Step {
        void run() throws Exception;
    }

    private void after(byte[] output, Step step) throws Exception {
        final int before = saves;
        outputs.add(output);
        step.run();
        final long end = System.currentTimeMillis() + 10_000;
        while (saves == before && System.currentTimeMillis() < end) {
            Thread.sleep(2);
        }
        assertEquals("one call of the core", before + 1, saves);
    }

    private void command(byte[] command, byte[] output) throws Exception {
        after(output, () -> host.send(command, null));
    }

    private void answer(int time, int task, int status, byte[] output) throws Exception {
        now = time;
        after(output, () -> status(task).add(status));
    }

    /** Afterwards the call number 2 waits for news. */
    private void sync() throws Exception {
        after(says(NO_EVENT, false, PLAIN), () -> host.listen(true));
        answer(100, 1, 200, says(Output.Event.SYNCED, true, NEWS));
        assertEquals(100, progress.syncedAt());
    }

    @Test
    public void anAnswerThatSaysMaintenanceIsNoSync() throws Exception {
        sync();
        answer(200, 2, 200, says(NO_EVENT, false));
        assertEquals("the server cannot answer now", 100, progress.syncedAt());
        command(Command.tick(), says(NO_EVENT, false, PLAIN, NEWS));
        answer(210, 3, 200, says(NO_EVENT, false));
        assertEquals("another call says nothing of what is new", 100, progress.syncedAt());
        answer(260, 4, 200, says(NO_EVENT, false, NEWS));
        assertEquals("nothing new, it waits again", 260, progress.syncedAt());
        assertNull(progress.last(9999));
    }

    @Test
    public void theFirstPageOfManyIsNoSync() throws Exception {
        sync();
        answer(200, 2, 200, says(NO_EVENT, true, NEWS));
        assertEquals("there may be more", 100, progress.syncedAt());
        answer(201, 3, 200, says(NO_EVENT, true, NEWS));
        assertEquals(100, progress.syncedAt());
        answer(251, 4, 200, says(NO_EVENT, false, NEWS));
        assertEquals("that was all", 251, progress.syncedAt());
        answer(260, 5, 200, says(NO_EVENT, false, PLAIN));
        assertEquals("to be asked anew", 251, progress.syncedAt());
        answer(261, 6, 200, says(Output.Event.SYNCED, true, NEWS));
        assertEquals("the core says so", 261, progress.syncedAt());
    }

    @Test
    public void aDeviceBeingConnectedHasNotSynced() throws Exception {
        command(Command.join("123456789", new Session(5, 1700000000, 4, "Android", "Pixel")), says(NO_EVENT, false, NEWS));
        answer(150, 1, 200, says(NO_EVENT, false, NEWS));
        assertEquals("nobody has approved yet", 0, progress.syncedAt());
        command(Command.stopPairing(), says(NO_EVENT, false));
        answer(160, 2, 200, says(NO_EVENT, false, NEWS));
        assertEquals("the answer comes after the end", 0, progress.syncedAt());
    }

    @Test
    public void connectingAnotherDevice() throws Exception {
        sync();
        command(Command.invite(false), says(NO_EVENT, false, NEWS));
        answer(150, 3, 200, says(NO_EVENT, false, NEWS));
        assertEquals("all is known here", 150, progress.syncedAt());
        answer(160, 2, 200, says(NO_EVENT, false));
        answer(170, 4, 200, says(NO_EVENT, false, NEWS, NEWS));
        assertEquals("the call for the other device does not say that all has come", 150, progress.syncedAt());
        answer(180, 5, 200, says(Output.Event.PAIRING_FAILED, false));
        command(Command.tick(), says(NO_EVENT, false, NEWS));
        answer(230, 7, 200, says(NO_EVENT, false, NEWS));
        assertEquals(230, progress.syncedAt());
    }

    @Test
    public void filesFailWhileNewsAreAnswered() throws Exception {
        sync();
        command(Command.tick(), says(NO_EVENT, false, LARGE));
        answer(200, 3, 500, says(NO_EVENT, false, LARGE));
        answer(230, 2, 200, says(NO_EVENT, false, NEWS));
        assertNull("one is no error yet", progress.last(230));
        assertEquals(230, progress.syncedAt());
        answer(259, 4, 500, says(NO_EVENT, false, LARGE));
        answer(260, 5, 200, says(NO_EVENT, false, NEWS));
        assertNull(progress.last(260));
        answer(262, 6, 500, says(NO_EVENT, false, LARGE));
        answer(265, 7, 200, says(NO_EVENT, false, NEWS));
        assertTrue("for a minute already", progress.last(265) != null && progress.last(265).time == 262);
        assertEquals("the records are there all the same", 265, progress.syncedAt());
    }

    @Test
    public void filesThatWentOnInBetween() throws Exception {
        sync();
        command(Command.tick(), says(NO_EVENT, false, LARGE));
        answer(200, 3, 500, says(NO_EVENT, false, LARGE));
        answer(230, 2, 200, says(NO_EVENT, false, NEWS));
        answer(240, 4, 200, says(NO_EVENT, false, LARGE));
        answer(262, 6, 500, says(NO_EVENT, false, LARGE));
        answer(270, 5, 200, says(NO_EVENT, false, NEWS));
        assertNull("a file has gone through meanwhile", progress.last(9999));
        answer(322, 7, 500, says(NO_EVENT, false));
        assertEquals("since the next failure", 322, progress.last(322).time);
    }
}
