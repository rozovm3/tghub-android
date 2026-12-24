package org.telegram.tghub.sync;

import java.io.ByteArrayOutputStream;

/**
 * {@code tghub-sync://join?h=…&id=…&t=…} and {@code tghub-sync://server?h=…&id=…}: the address of a server, its key and
 * the token of an invitation. Taken strictly and never written to a log.
 */
public final class Link {

    public static final String SCHEME = "tghub-sync:";

    /** host or host:port */
    public final String host;
    /** The server's Ed25519 key, 32 bytes. */
    public final byte[] server;
    /** 16 bytes, or null in a link to a server. */
    public final byte[] token;

    /** A server that is known already, without an invitation. */
    public static Link known(String host, byte[] server) {
        return new Link(host, server, null);
    }

    private Link(String host, byte[] server, byte[] token) {
        this.host = host;
        this.server = server;
        this.token = token;
    }

    public static boolean looksLike(String text) {
        return text != null && text.trim().regionMatches(true, 0, SCHEME, 0, SCHEME.length());
    }

    /** Null if it is not such a link. */
    public static Link parse(String text) {
        if (text == null) {
            return null;
        }
        final String link = text.trim();
        final boolean join;
        final String query;
        if (link.length() > 1024) {
            return null;
        } else if (link.startsWith("tghub-sync://join?")) {
            join = true;
            query = link.substring("tghub-sync://join?".length());
        } else if (link.startsWith("tghub-sync://server?")) {
            join = false;
            query = link.substring("tghub-sync://server?".length());
        } else {
            return null;
        }
        String host = null;
        byte[] server = null, token = null;
        for (String field : query.split("&", -1)) {
            final int equals = field.indexOf('=');
            if (equals < 0) {
                return null;
            }
            final String name = field.substring(0, equals), value = field.substring(equals + 1);
            switch (name) {
                case "h":
                    if (host != null || !isHost(value)) {
                        return null;
                    }
                    host = value;
                    break;
                case "id":
                    if (server != null || (server = base64(value, 32)) == null) {
                        return null;
                    }
                    break;
                case "t":
                    if (token != null || (token = base64(value, 16)) == null) {
                        return null;
                    }
                    break;
                default:
                    break;
            }
        }
        if (host == null || server == null || join != (token != null)) {
            return null;
        }
        return new Link(host, server, token);
    }

    /** Small letters, digits, dots, hyphens, a port, or an IPv6 address in brackets: nothing that could lead elsewhere. */
    public static boolean isHost(String text) {
        if (text.isEmpty() || text.length() > 255) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.' || c == '-' || c == ':' || c == '[' || c == ']')) {
                return false;
            }
        }
        return Http.Address.parse(text) != null;
    }

    private static byte[] base64(String text, int size) {
        if (text.length() != (size * 8 + 5) / 6) {
            return null;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(size);
        int bits = 0, count = 0;
        for (int i = 0; i < text.length(); i++) {
            final int digit = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".indexOf(text.charAt(i));
            if (digit < 0) {
                return null;
            }
            bits = bits << 6 | digit;
            count += 6;
            if (count >= 8) {
                count -= 8;
                out.write(bits >> count);
                bits &= (1 << count) - 1;
            }
        }
        return bits == 0 && out.size() == size ? out.toByteArray() : null;
    }
}
