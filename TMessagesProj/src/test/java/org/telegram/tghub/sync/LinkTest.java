package org.telegram.tghub.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LinkTest {

    private static final String KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8";
    private static final String TOKEN = "AAECAwQFBgcICQoLDA0ODw";

    @Test
    public void good() {
        final Link link = Link.parse(" tghub-sync://join?h=sync.example.org:8443&id=" + KEY + "&t=" + TOKEN + "&new=1\n");
        assertEquals("sync.example.org:8443", link.host);
        assertEquals("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f", CodecTest.hex(link.server));
        assertEquals("000102030405060708090a0b0c0d0e0f", CodecTest.hex(link.token));
        assertNull(Link.parse("tghub-sync://server?id=" + KEY + "&h=example.org").token);
        assertNotNull(Link.parse("tghub-sync://server?id=" + KEY + "&h=[2001:db8::1]:444"));
        assertTrue(Link.looksLike("TGHUB-sync://x"));
        assertFalse(Link.looksLike("https://example.org"));
    }

    @Test
    public void bad() {
        for (String text : new String[]{null, "", "tghub-sync://", "https://join?h=a&id=" + KEY + "&t=" + TOKEN,
            "tghub-sync://join?h=a&id=" + KEY, // no token
            "tghub-sync://server?h=a&id=" + KEY + "&t=" + TOKEN,
            "tghub-sync://join?id=" + KEY + "&t=" + TOKEN,
            "tghub-sync://join?h=a&h=b&id=" + KEY + "&t=" + TOKEN,
            "tghub-sync://join?h=a&id=" + KEY + "&id=" + KEY + "&t=" + TOKEN,
            "tghub-sync://join?h=a&id=" + KEY + "A&t=" + TOKEN,
            "tghub-sync://join?h=a&id=" + KEY.substring(1) + "&t=" + TOKEN,
            "tghub-sync://join?h=a&id=" + KEY.replace('8', '9') + "&t=" + TOKEN, // bits after the end
            "tghub-sync://join?h=a&id=" + KEY + "&t=" + TOKEN + "=", "tghub-sync://join?h=a&id=" + KEY + "&t=" + TOKEN + "&&",
            "tghub-sync://join?h=a&id=" + KEY.replace('A', '+') + "&t=" + TOKEN}) {
            assertNull(String.valueOf(text), Link.parse(text));
        }
        for (String host : new String[]{"", "a/b", "a@b", "a?b", "a#b", "A.org", "a b", "a:", "a:0", "a:65536", "a:1:2", "a%2fb", "[::1", "[a]",
            "[::1]x", "::1", "-a", "a..b", ".a", "a\\b", "пример"}) {
            assertNull(host, Link.parse("tghub-sync://join?h=" + host + "&id=" + KEY + "&t=" + TOKEN));
        }
    }

    @Test
    public void onlyThisDeviceIsLocal() {
        assertTrue(Http.Address.parse("127.0.0.1:8080").local);
        assertTrue(Http.Address.parse("localhost").local);
        for (String host : new String[]{"127.0.0.2", "10.0.0.1", "localhost.example.org", "127.0.0.1.example.org", "0.0.0.0", "[::1]"}) {
            assertFalse(host, Http.Address.parse(host).local);
        }
        assertFalse(Http.Address.parse("example.org").mayMoveTo(Http.Address.parse("localhost")));
        assertTrue(Http.Address.parse("example.org").mayMoveTo(Http.Address.parse("example.net:444")));
    }
}
