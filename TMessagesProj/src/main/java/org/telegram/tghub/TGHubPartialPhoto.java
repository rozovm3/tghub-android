package org.telegram.tghub;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * A photo TGHub for Windows had loaded only in part and passed on: Telegram Desktop keeps such a file with a mark before
 * it. The bytes after the mark are the beginning of a JPEG. Not every Android version decodes one that just stops, so
 * it is given an end for showing; the saved copy stays as it came.
 */
final class TGHubPartialPhoto {

    private static final byte[] MARK = "partial:".getBytes(StandardCharsets.US_ASCII);

    /** A photo of Telegram's is far smaller. */
    private static final int MOST = 32 * 1024 * 1024;

    private TGHubPartialPhoto() {
    }

    /** Whether this is only a part of a photo, with the mark that says so: the whole one takes its place if it comes. */
    static boolean is(File file) {
        if (file.length() <= MARK.length) {
            return false;
        }
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            final byte[] start = new byte[MARK.length];
            in.readFully(start);
            return Arrays.equals(start, MARK);
        } catch (IOException e) {
            return false;
        }
    }

    /** What there is of the photo as a file of its own, or null if nothing of it can be shown. */
    static byte[] read(File file) throws IOException {
        if (file.length() > MOST) {
            return null;
        }
        final byte[] data = new byte[(int) file.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            in.readFully(data);
        }
        return complete(Arrays.copyOfRange(data, Math.min(MARK.length, data.length), data.length));
    }

    /**
     * A JPEG that was cut off, up to its last usable byte and with an end mark. Null if it is none or stops before the
     * first line of the picture.
     */
    static byte[] complete(byte[] data) {
        if (data.length < 4 || (data[0] & 0xff) != 0xff || (data[1] & 0xff) != 0xd8) {
            return null;
        }
        boolean picture = false;
        int at = 2, end = data.length;
        while (at < data.length) {
            // at: where a segment starts, FF and its number; more FF before the number are allowed
            int number = at;
            while (number < data.length && (data[number] & 0xff) == 0xff) {
                number++;
            }
            if (number == at) {
                return null;
            }
            if (number >= data.length) {
                end = at;
                break;
            }
            final int marker = data[number] & 0xff;
            if (marker == 0xd9) {
                return picture ? data : null;
            }
            if (marker == 0x01 || marker >= 0xd0 && marker <= 0xd7) {
                at = number + 1;
                continue;
            }
            if (number + 2 >= data.length) {
                end = at;
                break;
            }
            final int next = number + 1 + ((data[number + 1] & 0xff) << 8 | data[number + 2] & 0xff);
            if (next > data.length || marker == 0xda && next == data.length) {
                end = at;
                break;
            }
            at = next;
            if (marker == 0xda) {
                picture = true;
                while (at < data.length && !((data[at] & 0xff) == 0xff && (at + 1 == data.length || isMarker(data[at + 1] & 0xff)))) {
                    at++;
                }
                end = at;
            }
        }
        if (!picture) {
            return null;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(end + 2);
        out.write(data, 0, end);
        out.write(0xff);
        out.write(0xd9);
        return out.toByteArray();
    }

    /** What follows an FF within the lines of the picture: 0 is a plain FF, D0 to D7 only divide them. */
    private static boolean isMarker(int next) {
        return next != 0 && !(next >= 0xd0 && next <= 0xd7);
    }
}
