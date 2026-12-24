package org.telegram.tghub.sync;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The subset of deterministic CBOR (RFC 8949, 4.2.1) that TGHub Sync's core speaks: unsigned integers, byte and text
 * strings, arrays and null, definite lengths, the shortest heads. The reader takes exactly what the writer makes:
 * anything else is {@link Malformed}, never a crash, and nothing is allocated by a length that was not checked.
 */
public final class Cbor {

    private static final int UINT = 0;
    private static final int BYTES = 2;
    private static final int TEXT = 3;
    private static final int ARRAY = 4;
    private static final int NULL = 0xf6;

    private Cbor() {
    }

    /** The bytes are not the one encoding of what was expected. */
    public static final class Malformed extends Exception {
        public Malformed() {
            super("malformed", null, false, false);
        }
    }

    /** Something that is written as CBOR. */
    public interface Item {
        void write(Writer w);
    }

    /** How something is read. */
    public interface Read<T> {
        T read(Reader r) throws Malformed;
    }

    public static byte[] encode(Item item) {
        final Writer w = new Writer();
        item.write(w);
        return w.finish();
    }

    public static <T> T decode(byte[] bytes, Read<T> read) throws Malformed {
        final Reader r = new Reader(bytes);
        final T value = read.read(r);
        r.finish();
        return value;
    }

    public static final class Writer {
        private byte[] out = new byte[256];
        private int size;

        private void reserve(int more) {
            if (out.length - size < more) {
                out = Arrays.copyOf(out, Math.max(out.length * 2, size + more));
            }
        }

        private void head(int major, long value) {
            reserve(9);
            final int m = major << 5;
            final int bytes;
            // unsigned comparisons: an id may use the top bit
            if (value >= 0 && value < 24) {
                out[size++] = (byte) (m | (int) value);
                return;
            } else if (value >= 0 && value <= 0xff) {
                out[size++] = (byte) (m | 24);
                bytes = 1;
            } else if (value >= 0 && value <= 0xffff) {
                out[size++] = (byte) (m | 25);
                bytes = 2;
            } else if (value >= 0 && value <= 0xffffffffL) {
                out[size++] = (byte) (m | 26);
                bytes = 4;
            } else {
                out[size++] = (byte) (m | 27);
                bytes = 8;
            }
            for (int i = bytes - 1; i >= 0; i--) {
                out[size++] = (byte) (value >>> (8 * i));
            }
        }

        /** An unsigned integer; a negative long stands for one above 2^63. */
        public Writer uint(long value) {
            head(UINT, value);
            return this;
        }

        public Writer bool(boolean value) {
            return uint(value ? 1 : 0);
        }

        public Writer bytes(byte[] value) {
            head(BYTES, value.length);
            raw(value);
            return this;
        }

        public Writer text(String value) {
            final byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
            head(TEXT, utf8.length);
            raw(utf8);
            return this;
        }

        public Writer array(int items) {
            head(ARRAY, items);
            return this;
        }

        public Writer none() {
            reserve(1);
            out[size++] = (byte) NULL;
            return this;
        }

        public Writer item(Item value) {
            value.write(this);
            return this;
        }

        public Writer optional(Item value) {
            return value == null ? none() : item(value);
        }

        public Writer optionalBytes(byte[] value) {
            return value == null ? none() : bytes(value);
        }

        public Writer optionalText(String value) {
            return value == null ? none() : text(value);
        }

        public Writer optionalUint(Long value) {
            return value == null ? none() : uint(value);
        }

        public Writer list(java.util.List<? extends Item> items) {
            array(items.size());
            for (Item item : items) {
                item.write(this);
            }
            return this;
        }

        private void raw(byte[] value) {
            reserve(value.length);
            System.arraycopy(value, 0, out, size, value.length);
            size += value.length;
        }

        public byte[] finish() {
            final byte[] result = Arrays.copyOf(out, size);
            Arrays.fill(out, (byte) 0); // it may have held a key
            return result;
        }
    }

    public static final class Reader {
        private final byte[] in;
        private int at;

        public Reader(byte[] in) {
            this.in = in;
        }

        private int remaining() {
            return in.length - at;
        }

        private long head(int major) throws Malformed {
            if (remaining() < 1) {
                throw new Malformed();
            }
            final int first = in[at] & 0xff;
            if (first >> 5 != major) {
                throw new Malformed();
            }
            final int low = first & 31;
            if (low < 24) {
                at++;
                return low;
            }
            if (low > 27) {
                throw new Malformed();
            }
            final int bytes = 1 << (low - 24);
            if (remaining() < 1 + bytes) {
                throw new Malformed();
            }
            long value = 0;
            for (int i = 1; i <= bytes; i++) {
                value = value << 8 | in[at + i] & 0xff;
            }
            // only the shortest head
            final boolean shortest = bytes == 1 ? value >= 24 : bytes == 2 ? value > 0xff : bytes == 4 ? value > 0xffff
                : value < 0 || value > 0xffffffffL;
            if (!shortest) {
                throw new Malformed();
            }
            at += 1 + bytes;
            return value;
        }

        /** Any unsigned integer; one above 2^63 comes as a negative long. */
        public long uint() throws Malformed {
            return head(UINT);
        }

        /** At most 2^32 - 1. */
        public long uint32() throws Malformed {
            final long value = uint();
            if (value < 0 || value > 0xffffffffL) {
                throw new Malformed();
            }
            return value;
        }

        /** A u32 that has to fit Telegram's int (dates and ids). */
        public int int31() throws Malformed {
            final long value = uint();
            if (value < 0 || value > Integer.MAX_VALUE) {
                throw new Malformed();
            }
            return (int) value;
        }

        /** A number out of 0 … max. */
        public int code(int max) throws Malformed {
            final long value = uint();
            if (value < 0 || value > max) {
                throw new Malformed();
            }
            return (int) value;
        }

        public boolean bool() throws Malformed {
            return code(1) == 1;
        }

        private int length(int major) throws Malformed {
            final long length = head(major);
            if (length < 0 || length > remaining()) {
                throw new Malformed();
            }
            return (int) length;
        }

        public byte[] bytes() throws Malformed {
            final int length = length(BYTES);
            final byte[] value = Arrays.copyOfRange(in, at, at + length);
            at += length;
            return value;
        }

        public byte[] fixed(int size) throws Malformed {
            final byte[] value = bytes();
            if (value.length != size) {
                throw new Malformed();
            }
            return value;
        }

        public String text() throws Malformed {
            final int length = length(TEXT);
            try {
                final String value = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(in, at, length)).toString();
                at += length;
                return value;
            } catch (CharacterCodingException e) {
                throw new Malformed();
            }
        }

        /** How many items follow: at least one byte each. */
        public int array() throws Malformed {
            return length(ARRAY);
        }

        /** The array of a structure with this many fields. */
        public Reader tuple(int fields) throws Malformed {
            if (array() != fields) {
                throw new Malformed();
            }
            return this;
        }

        /** Whether null comes next; if so it is taken. */
        public boolean none() throws Malformed {
            if (remaining() < 1) {
                throw new Malformed();
            }
            if ((in[at] & 0xff) == NULL) {
                at++;
                return true;
            }
            return false;
        }

        public <T> T optional(Read<T> read) throws Malformed {
            return none() ? null : read.read(this);
        }

        public <T> java.util.ArrayList<T> list(Read<T> read) throws Malformed {
            final int count = array();
            final java.util.ArrayList<T> result = new java.util.ArrayList<>(Math.min(count, 1024));
            for (int i = 0; i < count; i++) {
                result.add(read.read(this));
            }
            return result;
        }

        /** Passes over one item, whatever it is. */
        public void skip() throws Malformed {
            long left = 1;
            while (left > 0) {
                left--;
                if (remaining() < 1) {
                    throw new Malformed();
                }
                final int first = in[at] & 0xff;
                if (first == NULL) {
                    at++;
                    continue;
                }
                switch (first >> 5) {
                    case UINT:
                        uint();
                        break;
                    case BYTES:
                        bytes();
                        break;
                    case TEXT:
                        text();
                        break;
                    case ARRAY:
                        left += array();
                        break;
                    default:
                        throw new Malformed();
                }
            }
        }

        public int position() {
            return at;
        }

        public byte[] since(int start) {
            return Arrays.copyOfRange(in, start, at);
        }

        public void finish() throws Malformed {
            if (remaining() != 0) {
                throw new Malformed();
            }
        }
    }
}
