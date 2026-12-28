package org.telegram.tghub.sync;

import java.util.List;

/** What the engine is told ({@code Command} in {@code core/src/engine/types.rs}), encoded. */
public final class Command {

    /** Records go to all devices. The other scope, "sensitive", is not used in this version. */
    static final int MAIN = 0;

    private Command() {
    }

    private static byte[] variant(int number, Cbor.Item value) {
        return Cbor.encode(w -> w.array(2).uint(number).item(value));
    }

    private static byte[] unit(int number) {
        return variant(number, w -> w.array(0));
    }

    private static byte[] flag(int number, boolean value) {
        return variant(number, w -> w.bool(value));
    }

    /** Whether this is a setting of this device, which the engine repeats as an event. */
    public static boolean isSet(byte[] command) {
        return is(command, 21);
    }

    /** Whether this asks for the whole state once more. */
    public static boolean isShow(byte[] command) {
        return is(command, 23);
    }

    /** Whether another device is to be connected, or this one. */
    static boolean beginsPairing(byte[] command) {
        return is(command, 11) || is(command, 30);
    }

    static boolean stopsPairing(byte[] command) {
        return is(command, 32);
    }

    private static boolean is(byte[] command, int number) {
        // From 24 on a number has a byte of its own
        final int at = number < 24 ? 1 : 2;
        return command != null && command.length > at && command[0] == (byte) 0x82 && (at == 1 || command[1] == 0x18) && command[at] == number;
    }

    public static byte[] tick() {
        return unit(0);
    }

    /** The result of a task; null: it failed. */
    public static byte[] answer(long task, byte[] result) {
        return variant(1, w -> w.array(2).uint(task).optionalBytes(result));
    }

    public static byte[] listen(boolean active) {
        return flag(2, active);
    }

    public static byte[] resume() {
        return unit(3);
    }

    public static byte[] create(byte[] invite, byte[] member, Session session) {
        return variant(10, w -> w.array(3).optionalBytes(invite).optionalBytes(member).item(session));
    }

    public static byte[] join(String code, Session session) {
        return variant(11, w -> w.array(2).text(code).item(session));
    }

    public static byte[] record(Records.Body body) {
        return variant(20, w -> w.array(2).uint(MAIN).item(body));
    }

    public static byte[] set(Records.Setting setting) {
        return variant(21, setting);
    }

    /** One line of what the device holds; kind -1: messages without media. */
    public static final class Held implements Cbor.Item, Comparable<Held> {
        public final int kind;
        public final long count;
        public final long bytes;

        public Held(int kind, long count, long bytes) {
            this.kind = kind;
            this.count = count;
            this.bytes = bytes;
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(3).optionalUint(kind < 0 ? null : (long) kind).uint(count).uint(bytes);
        }

        @Override
        public int compareTo(Held other) {
            return Integer.compare(kind, other.kind);
        }
    }

    public static byte[] held(List<Held> held) {
        final List<Held> sorted = Records.sorted(held);
        return variant(22, w -> w.list(sorted));
    }

    public static byte[] show(byte[] from) {
        return variant(23, w -> w.optionalBytes(from));
    }

    public static byte[] invite(boolean insist) {
        return flag(30, insist);
    }

    public static byte[] approve(boolean yes) {
        return flag(31, yes);
    }

    public static byte[] stopPairing() {
        return unit(32);
    }

    /** since: milliseconds, or null. */
    public static byte[] revoke(byte[] device, boolean ended, Long since) {
        return variant(33, w -> w.array(3).bytes(device).bool(ended).optionalUint(since));
    }

    public static byte[] leave() {
        return unit(34);
    }

    public static byte[] upload(Records.Target target, long size, byte[] content, boolean again) {
        return variant(40, w -> w.array(5).uint(MAIN).item(target).uint(size).bytes(content).bool(again));
    }

    public static byte[] download(Records.StoredFile file) {
        return variant(41, w -> {
            w.array(2).uint(MAIN);
            file.fields(w);
        });
    }

    public static byte[] cancel(Records.Target target) {
        return variant(42, target);
    }

    public static byte[] uploads(boolean allowed) {
        return flag(43, allowed);
    }

    public static byte[] cleanup() {
        return unit(44);
    }

    public static byte[] rewrap() {
        return unit(45);
    }

    public static byte[] usage() {
        return unit(46);
    }
}
