package org.telegram.tghub.sync;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class CodecTest {

    static String hex(byte[] bytes) {
        final StringBuilder result = new StringBuilder();
        for (byte b : bytes) {
            result.append(String.format("%02x", b));
        }
        return result.toString();
    }

    static byte[] bytes(String hex) {
        final byte[] result = new byte[hex.length() / 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        return result;
    }

    /** The table in docs/engine.md of the core. */
    @Test
    public void examplesOfTheCore() {
        assertEquals("820080", hex(Command.tick()));
        assertEquals("820201", hex(Command.listen(true)));
        assertEquals("8201821903e8f6", hex(Command.answer(1000, null)));
        assertEquals("82018201420102", hex(Command.answer(1, new byte[]{1, 2})));
        assertEquals("821482008202838202182a82821a6553f10007821a6553f10019012cf6", hex(Command.record(new Records.EraseMessages(
            new Records.Peer(Records.CHANNEL, 42), Arrays.asList(new Records.MsgId(1700000000, 300), new Records.MsgId(1700000000, 7),
            new Records.MsgId(1700000000, 7)), null))));
    }

    @Test
    public void whatBeginsAndEndsAPairing() {
        final Session session = new Session(5, 1700000000, 4, "Android", "Pixel");
        assertTrue(Command.beginsPairing(Command.invite(false)) && Command.beginsPairing(Command.invite(true)));
        assertTrue(Command.beginsPairing(Command.join("123456789", session)));
        assertTrue(Command.stopsPairing(Command.stopPairing()));
        for (byte[] other : new byte[][]{Command.tick(), Command.listen(true), Command.answer(30, null), Command.approve(true), Command.leave(), null}) {
            assertTrue(!Command.beginsPairing(other) && !Command.stopsPairing(other));
        }
    }

    @Test
    public void numbersHaveOneForm() throws Exception {
        for (long value : new long[]{0, 23, 24, 255, 256, 65535, 65536, 0xffffffffL, 0x100000000L, Long.MAX_VALUE, Long.MIN_VALUE, -1}) {
            final byte[] encoded = Cbor.encode(w -> w.uint(value));
            assertEquals(value, (long) Cbor.decode(encoded, Cbor.Reader::uint));
        }
        assertEquals("1bffffffffffffffff", hex(Cbor.encode(w -> w.uint(-1))));
        for (String wrong : new String[]{"1817", "1800", "190018", "1900ff", "1a0000ffff", "1b00000000ffffffff", "1c", "1f", "18", "1901", "20", "f4", "f7", "", "0000"}) {
            malformed(wrong, Cbor.Reader::uint);
        }
    }

    private static void malformed(String hex, Cbor.Read<?> read) {
        try {
            Cbor.decode(bytes(hex), read);
        } catch (Cbor.Malformed e) {
            return;
        }
        fail(hex);
    }

    @Test
    public void lengthsAreChecked() {
        for (String wrong : new String[]{"41", "5affffffff00", "5bffffffffffffffff", "5f", "62c328", "61ff", "63eda080"}) {
            malformed(wrong, r -> {
                if (wrong.startsWith("6")) {
                    return r.text();
                }
                return r.bytes();
            });
        }
        malformed("9affffffff", r -> r.list(Cbor.Reader::uint));
        malformed("9bffffffffffffffff80", r -> {
            r.skip();
            return null;
        });
        malformed("81a0", r -> {
            r.skip();
            return null;
        });
    }

    /** Arrays nested a thousand times must not exhaust the stack. */
    @Test
    public void skipsWithoutRecursion() throws Exception {
        final byte[] deep = new byte[1_000_000];
        Arrays.fill(deep, (byte) 0x81);
        deep[deep.length - 1] = 0;
        Cbor.decode(deep, r -> {
            r.skip();
            return null;
        });
    }

    static Records.Copy copy() {
        final Records.Content content = new Records.Content();
        content.from = new Records.Peer(Records.USER, 5_000_000_000L);
        content.edited = 1700000100L;
        content.topic = 17L;
        content.group = 1L << 63;
        content.author = "автор";
        content.viaBot = 77L;
        content.text = new Records.Text("Привет 👋", Arrays.asList(
            new Records.Entity(7, 2, Records.CUSTOM_EMOJI, 55L, null), new Records.Entity(0, 6, Records.TEXT_URL, null, "https://example.org/"),
            new Records.Entity(0, 6, Records.BOLD, null, null), new Records.Entity(8, 9, Records.ITALIC, null, null)));
        content.described = "Опрос";
        content.media = new Records.Media();
        content.media.kind = Records.VIDEO;
        content.media.size = 1L << 33;
        content.media.name = "a.mp4";
        content.media.width = 1920L;
        content.media.durationMs = 15500L;
        content.media.spoiler = true;
        content.media.preview = new byte[]{1, 2, 3};
        content.reply = new Records.Reply(new Records.Peer(Records.GROUP, 9), 3L, new Records.Text("цитата", Collections.emptyList()));
        content.forward = new Records.Forward(null, "Имя", 1690000000, null, null);
        content.views = 12L;
        content.reactions.add(Records.Reaction.emoji("👍", 3));
        content.reactions.add(Records.Reaction.custom(99, 1));
        content.reactions.add(Records.Reaction.star(2));
        return new Records.Copy(new Records.MsgKey(new Records.Peer(Records.CHANNEL, 42), 1700000000, 7), 1700000200,
            Records.DELETED | Records.POST, content);
    }

    static List<Records.Body> bodies() {
        final Records.Peer peer = new Records.Peer(Records.USER, 5);
        final Records.MsgKey key = new Records.MsgKey(peer, 1700000000, 7);
        final Records.Version version = new Records.Version(key, 1700000001, 1700000002, new Records.Text("было", Collections.emptyList()), copy().content.media);
        return Arrays.asList(copy(), version,
            new Records.EraseMessages(peer, Collections.singletonList(key.within()), 1700000005L),
            new Records.EraseVersions(peer, Collections.singletonList(version.key()), null),
            new Records.EraseMedia(peer, Collections.singletonList(key.within()), Arrays.asList(Records.VIDEO, Records.PHOTO), null),
            new Records.EraseMedia(peer, Collections.singletonList(key.within()), Collections.emptyList(), null),
            new Records.OwnClear(peer, key.within(), 1700000006),
            new Records.Seen(peer, 4L, key.within()),
            new Records.StoredFile(Records.Target.of(version.key()), new byte[16], 1L << 32, new byte[32]),
            new Records.Evict(Collections.singletonList(new byte[16])));
    }

    @Test
    public void recordsComeBackAsTheyWere() throws Exception {
        for (Records.Body body : bodies()) {
            final Records.Body back = Cbor.decode(Cbor.encode(body), Records.Body::read);
            assertEquals(body.getClass(), back.getClass());
            assertEquals(body, back);
            assertEquals(hex(Cbor.encode(body)), hex(Cbor.encode(back)));
        }
        final Records.Copy back = (Records.Copy) Cbor.decode(Cbor.encode(copy()), Records.Body::read);
        assertEquals("Привет 👋", back.content.text.text);
        assertEquals("the one that does not fit the text is left out", 3, back.content.text.entities.size());
        assertEquals(Long.MIN_VALUE, (long) back.content.group);
        assertEquals(1L << 33, back.content.media.size);
    }

    /** Whatever is damaged is an error of its own kind, or something else that is well formed: nothing else is thrown. */
    @Test
    public void damagedBytesDoNotCrash() {
        final Random random = new Random(7);
        int refused = 0, taken = 0;
        for (Records.Body body : bodies()) {
            final byte[] good = Cbor.encode(body);
            for (int length = 0; length < good.length; length++) {
                malformed(hex(Arrays.copyOf(good, length)), Records.Body::read);
            }
            for (int i = 0; i < 20_000; i++) {
                final byte[] bad = good.clone();
                for (int j = random.nextInt(3); j >= 0; j--) {
                    bad[random.nextInt(bad.length)] = (byte) random.nextInt(256);
                }
                try {
                    Cbor.decode(bad, Records.Body::read);
                    taken++;
                } catch (Cbor.Malformed e) {
                    refused++;
                }
            }
        }
        assertTrue(refused > taken);
    }

    @Test
    public void settingsOfAllKinds() throws Exception {
        final Records.Peer peer = new Records.Peer(Records.GROUP, 12);
        for (Records.SettingKey key : new Records.SettingKey[]{Records.SettingKey.saving(3), Records.SettingKey.ghost(7), Records.SettingKey.exception(peer, Records.SettingKey.TYPING)}) {
            final Records.Setting setting = new Records.Setting(key, 2);
            assertEquals(setting, Cbor.decode(Cbor.encode(setting), Records.Setting::read));
        }
        assertEquals("821582820282820118640282" + "0001", hex(Command.set(new Records.Setting(Records.SettingKey.exception(new Records.Peer(1, 100), 2), 1))));
    }

    @Test
    public void output() throws Exception {
        final Records.Copy copy = copy();
        final Session session = new Session(5, 1700000000, 4, "Android", "Pixel");
        final byte[] encoded = Cbor.encode(w -> {
            w.array(5).array(6);
            w.array(2).uint(0).array(2).uint(0).item(copy);
            w.array(2).uint(0).array(2).uint(0).array(2).uint(2).array(3).array(2).uint(0).uint(1).array(1).array(2).uint(0xffffffffL).uint(1).none(); // no such date
            w.array(2).uint(10).array(0);
            w.array(2).uint(11).array(2).array(2).uint(3).bytes(new byte[32]).array(1).array(6).bytes(new byte[16]).item(session).uint(9).bool(true).bool(false).bool(true);
            w.array(2).uint(41).array(2).uint(2).array(3).uint(1).array(0).array(1).bytes(new byte[16]);
            w.array(2).uint(99).array(0);
            w.array(2).array(3).bytes(new byte[]{1}).none().uint(0).array(3).bytes(new byte[]{2}).bytes(new byte[]{3}).uint(1);
            w.array(3);
            w.array(3).uint(1).none().array(2).uint(0).array(2).bytes(new byte[]{9}).uint(60);
            w.array(3).uint(2).uint(1).array(2).uint(1).array(1).bytes(new byte[]{8});
            w.array(3).uint(3).none().array(2).uint(2).array(4).item(Records.Target.of(copy.key)).bytes(new byte[16]).uint(1 << 20).uint(100);
            w.uint(1700000000000L).uint(4);
        });
        final Output output = Output.decode(encoded);
        assertEquals(copy, output.events.get(0).body);
        assertEquals("one event that cannot be is left out, the rest counts", Output.Event.UNKNOWN, output.events.get(1).kind);
        assertEquals(Output.Event.SYNCED, output.events.get(2).kind);
        assertTrue(output.events.get(3).devices.get(0).session.is(1700000000, 4, "Android", "Pixel"));
        assertTrue(output.events.get(3).devices.get(0).pending);
        assertEquals("kept and read again", "Pixel", Output.Event.decode(output.events.get(3).encoded).devices.get(0).session.model);
        assertEquals(Output.Event.STOP_FORK, output.events.get(4).reason);
        assertEquals(Output.Event.UNKNOWN, output.events.get(5).kind);
        assertNull(output.changes.get(0).value);
        assertEquals(Output.Change.SECRET, output.changes.get(1).kind);
        assertEquals(60, output.tasks.get(0).timeout);
        assertArrayEquals(new byte[]{8}, output.tasks.get(1).keys.get(0));
        assertEquals(copy.key, output.tasks.get(2).upload.copy);
        assertEquals(1700000000000L, (long) output.wake);
        assertEquals(4, output.queued);
        for (int length = 0; length < encoded.length; length++) {
            try {
                Output.decode(Arrays.copyOf(encoded, length));
                fail();
            } catch (Cbor.Malformed expected) {
                assertNotNull(expected);
            }
        }
    }

    /** Which devices a warning or a stop is about, and how many records were left behind. */
    @Test
    public void warningsNameTheirDevices() throws Exception {
        final byte[] one = new byte[16], two = new byte[16];
        Arrays.fill(one, (byte) 1);
        Arrays.fill(two, (byte) 2);
        final byte[] encoded = Cbor.encode(w -> {
            w.array(5).array(6);
            w.array(2).uint(40).array(2).uint(14).array(2).bytes(one).bytes(two);
            w.array(2).uint(40).array(2).uint(15).array(2).bytes(one).bytes(two);
            w.array(2).uint(40).array(2).uint(15).array(0);
            w.array(2).uint(40).array(2).uint(16).uint(300);
            w.array(2).uint(41).array(2).uint(3).bytes(two);
            w.array(2).uint(40).array(2).uint(17).array(0);
            w.array(0).array(0).none().uint(0);
        });
        final java.util.List<Output.Event> events = Output.decode(encoded).events;
        assertEquals(Output.Event.WARN_CONTRADICTS, events.get(0).reason);
        assertEquals(Output.Event.WARN_LEFT_OUT, events.get(1).reason);
        for (int i = 0; i < 2; i++) {
            assertTrue(Arrays.equals(one, events.get(i).about.get(0)) && Arrays.equals(two, events.get(i).about.get(1)));
        }
        assertEquals(0, events.get(2).about.size());
        assertEquals(300, events.get(3).offset);
        assertEquals(Output.Event.STOP_LOG_FORK, events.get(4).reason);
        assertTrue(Arrays.equals(two, events.get(4).about.get(0)));
        assertEquals(Output.Event.WARN_NOT_CONNECTED, events.get(5).reason);
    }

    /** A device was disconnected, and why, as the one that did it says. */
    @Test
    public void whyADeviceWasRemoved() throws Exception {
        final byte[] one = new byte[16], two = new byte[16];
        Arrays.fill(one, (byte) 1);
        Arrays.fill(two, (byte) 2);
        final java.util.List<Output.Event> events = Output.decode(Cbor.encode(w -> {
            w.array(5).array(2);
            w.array(2).uint(12).array(3).bytes(one).array(1).bytes(two).bool(true);
            w.array(2).uint(12).array(3).bytes(one).array(0).bool(false);
            w.array(0).array(0).none().uint(0);
        })).events;
        assertTrue(events.get(0).kind == Output.Event.REMOVED && events.get(0).reason == 1);
        assertTrue(Arrays.equals(one, events.get(0).bytes) && Arrays.equals(two, events.get(0).about.get(0)));
        assertTrue(events.get(1).reason == 0 && events.get(1).about.isEmpty());
        assertEquals(1, Output.Event.decode(events.get(0).encoded).reason);
    }

    /** What a stolen device leaves behind: whose records are gone, who was disconnected with it, and its recovery key. */
    @Test
    public void whatComesWithAStolenDevice() throws Exception {
        final byte[] one = new byte[16], two = new byte[16];
        Arrays.fill(one, (byte) 1);
        Arrays.fill(two, (byte) 2);
        final Records.MsgKey key = new Records.MsgKey(new Records.Peer(Records.USER, 42), 1700000000, 7);
        final byte[] encoded = Cbor.encode(w -> {
            w.array(5).array(8);
            w.array(2).uint(5).array(3).uint(1).array(2).uint(0).item(Records.Target.of(key)).array(2).bytes(one).bytes(two);
            w.array(2).uint(5).array(3).uint(1).array(2).uint(2).array(2).item(key.peer).none().array(1).bytes(two);
            w.array(2).uint(5).array(3).uint(1).array(2).uint(3).item(Records.SettingKey.server(1)).array(0);
            w.array(2).uint(40).array(2).uint(18).array(2).bytes(one).bytes(two);
            w.array(2).uint(40).array(2).uint(19).bytes(two);
            w.array(2).uint(16).array(2).uint(1).array(1).bytes(one);
            w.array(2).uint(16).array(2).uint(2).array(0);
            w.array(2).uint(5).array(2).uint(1).array(2).uint(0).item(Records.Target.of(key)); // as the earlier core said it
            w.array(0).array(0).none().uint(0);
        });
        final java.util.List<Output.Event> events = Output.decode(encoded).events;
        assertEquals(key, events.get(0).target.copy);
        assertEquals(2, events.get(0).about.size());
        assertTrue(events.get(1).peer != null && events.get(1).root == null && Arrays.equals(two, events.get(1).about.get(0)));
        assertTrue(events.get(2).settingKey.group == Records.SettingKey.SERVER && events.get(2).settingKey.item == 1 && events.get(2).about.isEmpty());
        assertTrue(events.get(3).reason == Output.Event.WARN_ALSO_REMOVED && events.get(3).about.size() == 2);
        assertTrue(events.get(4).reason == Output.Event.WARN_NOTHING_SINCE && Arrays.equals(two, events.get(4).about.get(0)));
        assertTrue(events.get(5).kind == Output.Event.RECOVERY && events.get(5).reason == Output.Event.KEY_REPLACED && events.get(5).about.size() == 1);
        assertTrue(events.get(6).reason == Output.Event.KEY_DROPPED && events.get(6).about.isEmpty());
        assertEquals(Output.Event.UNKNOWN, events.get(7).kind);
    }

    @Test
    public void sessionTextsAreShort() {
        final StringBuilder model = new StringBuilder("a");
        for (int i = 0; i < 100; i++) {
            model.append('ж');
        }
        assertEquals(127, Session.shorten(model.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        assertEquals("", Session.shorten(null));
        assertTrue(new Session(0, 1, 2, "x", model.toString()).is(1, 2, "x", model.toString()));
    }
}
