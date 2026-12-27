package org.telegram.tghub.sync;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.Locale;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The one kind of request TGHub Sync makes: a {@code POST} that goes out once. No cookies, no redirects, no repetition,
 * no cache, no names of the application or the device. Always TLS with the system's certificates; unencrypted only to
 * this very device ({@code 127.0.0.1}, {@code localhost}), which is how a server is tried out on a computer.
 *
 * <p>Written on a plain socket so that a SOCKS proxy gets the name of the server and not this device's resolver, and so
 * that the rest of the application needs no permission for unencrypted connections.
 */
public final class Http {

    /** More than this is no answer of a Sync server. */
    static final int MAX_BODY = 16 * 1024 * 1024;
    private static final int MAX_LINE = 8 * 1024;
    private static final int MAX_LINES = 200;
    private static final int CONNECT_MS = 20_000;

    /** For tests: the names in certificates are checked by the system's verifier, whatever else checks them. */
    static HostnameVerifier verifier = HttpsURLConnection.getDefaultHostnameVerifier();
    static SSLSocketFactory tls = null;

    /** Where a server is. */
    public static final class Address {
        public final String host;
        public final int port;
        /** Without TLS: this device itself. */
        public final boolean local;

        private Address(String host, int port, boolean local) {
            this.host = host;
            this.port = port;
            this.local = local;
        }

        /** {@code host}, {@code host:port}, {@code [IPv6]} or {@code [IPv6]:port}; null if it is none of them. */
        public static Address parse(String text) {
            final String host, port;
            if (text.startsWith("[")) {
                final int end = text.indexOf(']');
                if (end < 0) {
                    return null;
                }
                host = text.substring(1, end);
                port = text.substring(end + 1);
                if (host.indexOf(':') < 0 || !host.matches("[0-9a-f:.]+") || !port.isEmpty() && !port.startsWith(":")) {
                    return null;
                }
            } else {
                final int colon = text.indexOf(':');
                host = colon < 0 ? text : text.substring(0, colon);
                port = colon < 0 ? "" : text.substring(colon);
                if (!host.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*")) {
                    return null;
                }
            }
            final boolean local = host.equals("127.0.0.1") || host.equals("localhost");
            int number = local ? 80 : 443;
            if (!port.isEmpty()) {
                if (!port.matches(":[0-9]{1,5}") || (number = Integer.parseInt(port.substring(1))) < 1 || number > 65535) {
                    return null;
                }
            }
            return new Address(host, number, local);
        }

        String header() {
            final String name = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
            return port == (local ? 80 : 443) ? name : name + ":" + port;
        }

        /** An address the server names itself may not turn an outside server into this device, nor the other way round. */
        public boolean mayMoveTo(Address other) {
            return other != null && other.local == local;
        }
    }

    /** The SOCKS5 proxy Telegram uses. */
    public static final class Socks {
        final String host;
        final int port;
        final String user;
        final String password;

        public Socks(String host, int port, String user, String password) {
            this.host = host;
            this.port = port;
            this.user = user == null ? "" : user;
            this.password = password == null ? "" : password;
        }
    }

    private final Address address;
    private final Socks proxy;
    private volatile Socket socket;
    private volatile boolean cancelled;
    private long deadline;

    /** How far the call has come. */
    private static final int TO_SERVER = 0, TO_PROXY = 1, TO_SECURE = 2, TO_ANSWER = 3;
    private int step;
    private int status;
    /** What has gone wrong, as {@link Progress} calls it: only its kind, never where or with whom. After {@link #post}. */
    private int kind, detail;

    public Http(Address address, Socks proxy) {
        this.address = address;
        this.proxy = proxy;
    }

    /** Ends the call from another thread. */
    public void cancel() {
        cancelled = true;
        close(socket);
    }

    private static void close(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** The body of the answer, whatever its status; null if there was none in time. Blocks. */
    public byte[] post(String path, byte[] body, long timeoutMs) {
        deadline = System.nanoTime() / 1_000_000 + timeoutMs;
        try {
            final Socket connection = connect();
            step = TO_ANSWER;
            final StringBuilder head = new StringBuilder();
            head.append("POST ").append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(address.header()).append("\r\n");
            head.append("Content-Type: application/cbor\r\n");
            head.append("Content-Length: ").append(body.length).append("\r\n");
            head.append("Connection: close\r\n\r\n");
            final byte[] first = head.toString().getBytes(StandardCharsets.US_ASCII);
            final byte[] request = new byte[first.length + body.length];
            System.arraycopy(first, 0, request, 0, first.length);
            System.arraycopy(body, 0, request, first.length, body.length);
            final OutputStream out = connection.getOutputStream();
            out.write(request);
            out.flush();
            final byte[] answer = answer(new In(connection));
            if (status < 200 || status > 299) {
                kind = status >= 502 && status <= 504 ? Progress.NO_ANSWER : status >= 400 ? Progress.REFUSED : Progress.OTHER;
                detail = status;
            }
            return answer;
        } catch (IOException | RuntimeException e) {
            explain(e);
            return null; // nothing about it goes into a log: it would name the server
        } finally {
            close(socket);
        }
    }

    int kind() {
        return kind;
    }

    int detail() {
        return detail;
    }

    private void explain(Exception e) {
        final boolean late = e instanceof SocketTimeoutException || System.nanoTime() / 1_000_000 >= deadline;
        kind = Progress.NO_ANSWER;
        if (step == TO_PROXY) {
            detail = Progress.PROXY;
        } else if (step == TO_SECURE) {
            kind = Progress.NOT_SECURE;
            detail = late ? Progress.TIMEOUT : isCertificate(e) ? Progress.CERTIFICATE : Progress.HANDSHAKE;
        } else if (late) {
            detail = Progress.TIMEOUT;
        } else if (step == TO_SERVER) {
            if (e instanceof ConnectException && String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("refused")) {
                kind = Progress.REFUSED;
                detail = Progress.CLOSED_PORT;
            } else {
                detail = e instanceof UnknownHostException ? Progress.NAME : Progress.NO_WAY;
            }
        } else {
            detail = e instanceof SocketException || e instanceof SSLException ? Progress.BROKEN_OFF : Progress.NOT_UNDERSTOOD;
        }
    }

    private static boolean isCertificate(Throwable e) {
        for (int depth = 0; e != null && depth < 10; e = e.getCause(), depth++) {
            if (e instanceof CertificateException || e instanceof SSLPeerUnverifiedException) {
                return true;
            }
        }
        return false;
    }

    private int left() throws IOException {
        final long left = deadline - System.nanoTime() / 1_000_000;
        if (left <= 0 || cancelled) {
            throw new IOException();
        }
        return (int) Math.min(left, Integer.MAX_VALUE);
    }

    private Socket connect() throws IOException {
        final Socket plain = new Socket();
        socket = plain;
        left(); // cancelled before there was a socket to close
        plain.setTcpNoDelay(true);
        if (proxy == null || address.local) {
            final InetAddress to = address.local ? InetAddress.getByAddress(new byte[]{127, 0, 0, 1}) : InetAddress.getByName(address.host);
            plain.connect(new InetSocketAddress(to, address.port), Math.min(left(), CONNECT_MS));
        } else {
            step = TO_PROXY;
            plain.connect(new InetSocketAddress(InetAddress.getByName(proxy.host), proxy.port), Math.min(left(), CONNECT_MS));
            plain.setSoTimeout(Math.min(left(), CONNECT_MS));
            socks(plain);
        }
        if (address.local) {
            return plain;
        }
        step = TO_SECURE;
        plain.setSoTimeout(Math.min(left(), CONNECT_MS));
        final SSLSocketFactory factory = tls != null ? tls : (SSLSocketFactory) SSLSocketFactory.getDefault();
        final SSLSocket secure = (SSLSocket) factory.createSocket(plain, address.host, address.port, true);
        socket = secure;
        try {
            final SSLParameters parameters = secure.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            secure.setSSLParameters(parameters);
        } catch (NoSuchMethodError ignored) {
            // before Android 7; the check below is made in any case
        }
        secure.startHandshake();
        if (!verifier.verify(address.host, secure.getSession())) {
            throw new SSLPeerUnverifiedException("");
        }
        return secure;
    }

    /** RFC 1928 and 1929. The proxy resolves the name. */
    private void socks(Socket through) throws IOException {
        final OutputStream out = through.getOutputStream();
        final InputStream in = through.getInputStream();
        final boolean named = !proxy.user.isEmpty() || !proxy.password.isEmpty();
        out.write(named ? new byte[]{5, 2, 0, 2} : new byte[]{5, 1, 0});
        out.flush();
        byte[] answer = exactly(in, 2);
        if (answer[0] != 5 || answer[1] != 0 && !(named && answer[1] == 2)) {
            throw new IOException();
        }
        if (answer[1] == 2) {
            final byte[] user = proxy.user.getBytes(StandardCharsets.UTF_8), password = proxy.password.getBytes(StandardCharsets.UTF_8);
            if (user.length > 255 || password.length > 255) {
                throw new IOException();
            }
            final ByteArrayOutputStream login = new ByteArrayOutputStream();
            login.write(1);
            login.write(user.length);
            login.write(user);
            login.write(password.length);
            login.write(password);
            out.write(login.toByteArray());
            out.flush();
            if (exactly(in, 2)[1] != 0) {
                throw new IOException();
            }
        }
        final ByteArrayOutputStream request = new ByteArrayOutputStream();
        request.write(new byte[]{5, 1, 0});
        if (address.host.indexOf(':') >= 0 || address.host.matches("[0-9.]+")) {
            final byte[] ip = InetAddress.getByName(address.host).getAddress(); // a literal: nothing is looked up
            request.write(ip.length == 4 ? 1 : 4);
            request.write(ip);
        } else {
            final byte[] name = IDN.toASCII(address.host).getBytes(StandardCharsets.US_ASCII);
            request.write(3);
            request.write(name.length);
            request.write(name);
        }
        request.write(address.port >> 8);
        request.write(address.port);
        out.write(request.toByteArray());
        out.flush();
        answer = exactly(in, 4);
        if (answer[0] != 5 || answer[1] != 0) {
            throw new IOException();
        }
        exactly(in, 2 + (answer[3] == 1 ? 4 : answer[3] == 4 ? 16 : answer[3] == 3 ? exactly(in, 1)[0] & 0xff : 0));
    }

    private static byte[] exactly(InputStream in, int count) throws IOException {
        final byte[] result = new byte[count];
        for (int at = 0; at < count; ) {
            final int read = in.read(result, at, count - at);
            if (read < 0) {
                throw new IOException();
            }
            at += read;
        }
        return result;
    }

    /** Reads with the one deadline of the whole call. */
    private final class In {
        private final Socket from;
        private final InputStream in;
        private final byte[] buffer = new byte[16 * 1024];
        private int at;
        private int end;

        In(Socket from) throws IOException {
            this.from = from;
            in = from.getInputStream();
        }

        private boolean more() throws IOException {
            from.setSoTimeout(left());
            at = 0;
            end = Math.max(0, in.read(buffer));
            return end > 0;
        }

        String line() throws IOException {
            final StringBuilder line = new StringBuilder();
            while (true) {
                if (at == end && !more()) {
                    throw new IOException();
                }
                final char c = (char) (buffer[at++] & 0xff);
                if (c == '\n') {
                    final int length = line.length();
                    return length > 0 && line.charAt(length - 1) == '\r' ? line.substring(0, length - 1) : line.toString();
                }
                if (line.length() >= MAX_LINE) {
                    throw new IOException();
                }
                line.append(c);
            }
        }

        /** Up to count bytes; fewer only at the end of the connection. */
        void copy(ByteArrayOutputStream to, long count) throws IOException {
            while (count > 0) {
                if (at == end && !more()) {
                    return;
                }
                final int part = (int) Math.min(count, end - at);
                to.write(buffer, at, part);
                at += part;
                count -= part;
            }
        }
    }

    private byte[] answer(In in) throws IOException {
        while (true) {
            final String status = in.line();
            if (!status.matches("HTTP/1\\.[01] [0-9]{3}( .*)?")) {
                throw new IOException();
            }
            long length = -1;
            boolean chunked = false;
            int lines = 0;
            for (String line = in.line(); !line.isEmpty(); line = in.line()) {
                final int colon = line.indexOf(':');
                if (++lines > MAX_LINES || colon <= 0) {
                    throw new IOException();
                }
                final String name = line.substring(0, colon).toLowerCase(Locale.ROOT), value = line.substring(colon + 1).trim();
                if (name.equals("content-length")) {
                    if (!value.matches("[0-9]{1,18}")) {
                        throw new IOException();
                    }
                    length = Long.parseLong(value);
                } else if (name.equals("transfer-encoding")) {
                    if (!value.equalsIgnoreCase("chunked")) {
                        throw new IOException();
                    }
                    chunked = true;
                }
            }
            final int code = Integer.parseInt(status.substring(9, 12));
            if (code >= 100 && code < 200) {
                continue;
            }
            this.status = code;
            return chunked ? chunks(in) : whole(in, length);
        }
    }

    private static byte[] whole(In in, long length) throws IOException {
        if (length > MAX_BODY) {
            throw new IOException();
        }
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        in.copy(body, length >= 0 ? length : MAX_BODY + 1L);
        if (length >= 0 && body.size() != length || body.size() > MAX_BODY) {
            throw new IOException();
        }
        return body.toByteArray();
    }

    private static byte[] chunks(In in) throws IOException {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        while (true) {
            String line = in.line();
            final int extension = line.indexOf(';');
            line = (extension < 0 ? line : line.substring(0, extension)).trim();
            if (!line.matches("[0-9a-fA-F]{1,8}")) {
                throw new IOException();
            }
            final long size = Long.parseLong(line, 16);
            if (size == 0) {
                int lines = 0;
                while (!in.line().isEmpty()) {
                    if (++lines > MAX_LINES) {
                        throw new IOException();
                    }
                }
                return body.toByteArray();
            }
            final long expected = body.size() + size;
            if (expected > MAX_BODY) {
                throw new IOException();
            }
            in.copy(body, size);
            if (body.size() != expected || !in.line().isEmpty()) {
                throw new IOException();
            }
        }
    }
}
