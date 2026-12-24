package org.telegram.tghub.sync;

import java.nio.charset.StandardCharsets;

/** A Telegram session as the devices name each other: from the {@code current} entry of {@code getAuthorizations}. */
public final class Session implements Cbor.Item {

    private static final int MAX_TEXT = 128;

    /** 0 for one's own: Telegram does not tell it. */
    public final long hash;
    public final long created;
    public final long apiId;
    public final String platform;
    public final String model;

    public Session(long hash, long created, long apiId, String platform, String model) {
        this.hash = hash;
        this.created = created;
        this.apiId = apiId;
        this.platform = shorten(platform);
        this.model = shorten(model);
    }

    static Session read(Cbor.Reader r) throws Cbor.Malformed {
        r.tuple(5);
        return new Session(r.uint(), r.uint(), r.uint(), r.text(), r.text());
    }

    @Override
    public void write(Cbor.Writer w) {
        w.array(5).uint(hash).uint(created).uint(apiId).text(platform).text(model);
    }

    /** Whether Telegram's entry with these fields is this session. */
    public boolean is(long created, long apiId, String platform, String model) {
        return this.created == created && this.apiId == apiId && this.platform.equals(shorten(platform)) && this.model.equals(shorten(model));
    }

    /** At most 128 bytes of UTF-8, without cutting a character. */
    static String shorten(String text) {
        if (text == null) {
            return "";
        }
        final byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        if (utf8.length <= MAX_TEXT) {
            return new String(utf8, StandardCharsets.UTF_8);
        }
        int end = MAX_TEXT;
        while ((utf8[end] & 0xc0) == 0x80) {
            end--;
        }
        return new String(utf8, 0, end, StandardCharsets.UTF_8);
    }
}
