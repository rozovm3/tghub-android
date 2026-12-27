package org.telegram.tghub.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

public class HttpTest {

    private interface Peer {
        void serve(Socket socket) throws Exception;
    }

    private static ServerSocket listen(Peer peer) throws Exception {
        final ServerSocket server = new ServerSocket(0, 5, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        final Thread thread = new Thread(() -> {
            while (true) {
                try (Socket socket = server.accept()) {
                    peer.serve(socket);
                } catch (Exception e) {
                    if (server.isClosed()) {
                        return;
                    }
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
        return server;
    }

    private static String request(Socket socket) throws Exception {
        final InputStream in = socket.getInputStream();
        final ByteArrayOutputStream all = new ByteArrayOutputStream();
        while (true) {
            final int b = in.read();
            if (b < 0) {
                return all.toString("ISO-8859-1");
            }
            all.write(b);
            final String text = all.toString("ISO-8859-1");
            final int end = text.indexOf("\r\n\r\n");
            if (end >= 0) {
                final String length = text.replaceAll("(?s).*Content-Length: ([0-9]+).*", "$1");
                if (all.size() == end + 4 + Integer.parseInt(length)) {
                    return text;
                }
            }
        }
    }

    private static byte[] ask(String answer) throws Exception {
        try (ServerSocket server = listen(socket -> {
            request(socket);
            socket.getOutputStream().write(answer.getBytes(StandardCharsets.ISO_8859_1));
        })) {
            return new Http(Http.Address.parse("127.0.0.1:" + server.getLocalPort()), null).post("/v1", new byte[]{1, 2}, 5000);
        }
    }

    @Test
    public void answers() throws Exception {
        assertEquals("abc", new String(ask("HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\nabcdef")));
        assertEquals("whatever the status", "abc", new String(ask("HTTP/1.1 503 No\r\ncontent-length:3\r\n\r\nabc")));
        assertEquals("abcde", new String(ask("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3;x=y\r\nabc\r\n2\r\nde\r\n0\r\nA: b\r\n\r\n")));
        assertEquals("until the end", "abc", new String(ask("HTTP/1.0 200\r\n\r\nabc")));
        assertEquals("abc", new String(ask("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\nabc")));
        assertEquals("a redirect is an answer, not followed", "", new String(ask("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:1/\r\nContent-Length: 0\r\n\r\n")));
    }

    @Test
    public void wrongAnswers() throws Exception {
        for (String answer : new String[]{"", "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nabc", "HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Length: 999999999\r\n\r\n", "SSH-2.0\r\n\r\n", "HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip\r\n\r\n",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nffffffff\r\n", "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n",
            "HTTP/1.1 200 OK\r\nno colon\r\n\r\n"}) {
            assertNull(answer, ask(answer));
        }
    }

    @Test
    public void goesOutOnceAndSaysLittle() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final String[] seen = new String[1];
        try (ServerSocket server = listen(socket -> {
            seen[0] = request(socket);
            calls.incrementAndGet();
        })) {
            final int port = server.getLocalPort();
            assertNull(new Http(Http.Address.parse("127.0.0.1:" + port), null).post("/v1", "body".getBytes(), 3000));
            Thread.sleep(200);
            assertEquals(1, calls.get());
            assertEquals("POST /v1 HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nContent-Type: application/cbor\r\nContent-Length: 4\r\nConnection: close\r\n\r\nbody", seen[0]);
        }
    }

    @Test
    public void endsInTimeAndWhenCancelled() throws Exception {
        try (ServerSocket server = listen(socket -> {
            request(socket);
            Thread.sleep(4000);
        })) {
            final Http.Address address = Http.Address.parse("127.0.0.1:" + server.getLocalPort());
            long start = System.nanoTime();
            assertNull(new Http(address, null).post("/v1", new byte[0], 300));
            assertTrue(System.nanoTime() - start < 2_000_000_000L);
        }
        try (ServerSocket server = listen(socket -> {
            request(socket);
            Thread.sleep(4000);
        })) {
            final Http http = new Http(Http.Address.parse("127.0.0.1:" + server.getLocalPort()), null);
            final Thread cancel = new Thread(() -> {
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ignored) {
                }
                http.cancel();
            });
            cancel.start();
            final long start = System.nanoTime();
            assertNull(http.post("/v1", new byte[0], 60_000));
            assertTrue(System.nanoTime() - start < 2_000_000_000L);
            assertNull("cancelled for good", http.post("/v1", new byte[0], 60_000));
        }
    }

    private static String kind(Http http, int timeout) {
        http.post("/v1", new byte[]{1, 2}, timeout);
        return http.kind() + "/" + http.detail();
    }

    private static String kind(int timeout, Peer peer) throws Exception {
        try (ServerSocket server = listen(peer)) {
            return kind(new Http(Http.Address.parse("127.0.0.1:" + server.getLocalPort()), null), timeout);
        }
    }

    private static Peer says(String answer) {
        return socket -> {
            request(socket);
            socket.getOutputStream().write(answer.getBytes(StandardCharsets.ISO_8859_1));
        };
    }

    /** What the user is told went wrong; the request itself is the same in all of these. */
    @Test
    public void saysWhatWentWrong() throws Exception {
        assertEquals("0/0", kind(5000, says("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")));
        assertEquals("behind a proxy of the server", Progress.NO_ANSWER + "/502", kind(5000, says("HTTP/1.1 502 Bad\r\nContent-Length: 0\r\n\r\n")));
        assertEquals(Progress.REFUSED + "/403", kind(5000, says("HTTP/1.1 403 No\r\nContent-Length: 0\r\n\r\n")));
        assertEquals(Progress.OTHER + "/302", kind(5000, says("HTTP/1.1 302 Found\r\nContent-Length: 0\r\n\r\n")));
        assertEquals(Progress.NO_ANSWER + "/" + Progress.NOT_UNDERSTOOD, kind(5000, says("SSH-2.0\r\n\r\n")));
        assertEquals(Progress.NO_ANSWER + "/" + Progress.TIMEOUT, kind(300, socket -> {
            request(socket);
            Thread.sleep(2000);
        }));
        final int closed;
        try (ServerSocket server = listen(socket -> { })) {
            closed = server.getLocalPort();
        }
        assertEquals(Progress.REFUSED + "/" + Progress.CLOSED_PORT, kind(new Http(Http.Address.parse("127.0.0.1:" + closed), null), 5000));
        try (ServerSocket server = listen(socket -> socket.getOutputStream().write("no TLS here at all".getBytes()))) {
            final Http.Address address = Http.Address.parse("nowhere.invalid");
            assertEquals("the proxy", Progress.NO_ANSWER + "/" + Progress.PROXY, kind(new Http(address, new Http.Socks("127.0.0.1", server.getLocalPort(), null, null)), 5000));
            assertEquals("no such name", Progress.NO_ANSWER + "/" + Progress.NAME, kind(new Http(address, null), 20_000));
        }
        try (ServerSocket server = listen(socket -> {
            socket.getInputStream().read(new byte[3]);
            socket.getOutputStream().write(new byte[]{5, 0});
            socket.getInputStream().read(new byte[64]);
            socket.getOutputStream().write(new byte[]{5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
            socket.getOutputStream().write("no TLS here at all".getBytes());
            socket.getInputStream().read(new byte[2048]);
        })) {
            assertEquals("not secure", Progress.NOT_SECURE + "/" + Progress.HANDSHAKE, kind(new Http(Http.Address.parse("nowhere.invalid"), new Http.Socks("127.0.0.1", server.getLocalPort(), null, null)), 5000));
        }
    }

    /** The proxy hears the name, with login, and nothing goes past it; then TLS begins, never plain text. */
    @Test
    public void throughSocks() throws Exception {
        final ByteArrayOutputStream heard = new ByteArrayOutputStream();
        try (ServerSocket server = listen(socket -> {
            final InputStream in = socket.getInputStream();
            read(in, heard, 4);
            socket.getOutputStream().write(new byte[]{5, 2});
            read(in, heard, 3 + 1 + 2);
            socket.getOutputStream().write(new byte[]{1, 0});
            read(in, heard, 5 + 15 + 2);
            socket.getOutputStream().write(new byte[]{5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
            read(in, heard, 3);
        })) {
            final Http.Socks proxy = new Http.Socks("127.0.0.1", server.getLocalPort(), "u", "pw");
            assertNull(new Http(Http.Address.parse("nowhere.invalid"), proxy).post("/v1", new byte[1], 5000));
        }
        final String all = CodecTest.hex(heard.toByteArray());
        assertTrue(all, all.startsWith("05020002" + "010175027077" + "050100030f" + CodecTest.hex("nowhere.invalid".getBytes()) + "01bb"));
        assertTrue("a TLS record: " + all, all.endsWith("160303") || all.endsWith("160301"));
    }

    private static void read(InputStream in, ByteArrayOutputStream to, int count) throws Exception {
        for (int i = 0; i < count; i++) {
            to.write(in.read());
        }
    }

    @Test
    public void aProxyThatRefusesIsNotPassedBy() throws Exception {
        try (ServerSocket server = listen(socket -> {
            socket.getInputStream().read(new byte[3]);
            socket.getOutputStream().write(new byte[]{5, (byte) 0xff});
        })) {
            assertNull(new Http(Http.Address.parse("nowhere.invalid"), new Http.Socks("127.0.0.1", server.getLocalPort(), null, null)).post("/v1", new byte[1], 5000));
        }
    }
}
