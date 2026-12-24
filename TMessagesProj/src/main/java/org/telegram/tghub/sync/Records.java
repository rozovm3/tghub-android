package org.telegram.tghub.sync;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * The records of TGHub Sync as its core defines them ({@code core/src/record.rs} of tghub-sync-core): a copy of a
 * message, a replaced version, erasures, marks, settings. The order of the fields is the format. Dates are seconds of
 * Telegram's time, text offsets UTF-16 units.
 */
public final class Records {

    public static final int USER = 0, GROUP = 1, CHANNEL = 2;

    /** Facts about a copy; once seen on any device they stay. */
    public static final int DELETED = 1, BURNED = 2, VIEWED = 4, KEPT_BY_ME = 8, NO_FORWARDS = 16, SELF_DESTRUCT = 32, OUTGOING = 64, POST = 128;

    public static final int PHOTO = 0, VIDEO = 1, ROUND = 2, FILE = 3, VOICE = 4, MUSIC = 5, GIF = 6, STICKER = 7;

    /** Longest preview and waveform the core accepts. */
    public static final int MAX_PREVIEW = 2048;

    private Records() {
    }

    // --- values with an order: sets are sorted, by fields or by bytes as the core compares them ---

    static int compareBytes(byte[] a, byte[] b) {
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            final int difference = (a[i] & 0xff) - (b[i] & 0xff);
            if (difference != 0) {
                return difference;
            }
        }
        return a.length - b.length;
    }

    /** Sorted and without repetitions, as every list that stands for a set has to be. */
    public static <T extends Comparable<T>> ArrayList<T> sorted(Collection<T> items) {
        return new ArrayList<>(new TreeSet<>(items));
    }

    static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private abstract static class Value implements Cbor.Item {
        @Override
        public final boolean equals(Object other) {
            return other != null && other.getClass() == getClass() && Arrays.equals(Cbor.encode(this), Cbor.encode((Value) other));
        }

        @Override
        public final int hashCode() {
            return Arrays.hashCode(Cbor.encode(this));
        }
    }

    public static final class Peer extends Value implements Comparable<Peer> {
        public final int kind;
        public final long id;

        public Peer(int kind, long id) {
            this.kind = kind;
            this.id = id;
        }

        static Peer read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            return new Peer(r.code(CHANNEL), r.uint());
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).uint(kind).uint(id);
        }

        @Override
        public int compareTo(Peer other) {
            return kind != other.kind ? Integer.compare(kind, other.kind) : Long.compareUnsigned(id, other.id);
        }
    }

    /** A message of a chat: the date Telegram gave it (never that of an edit) and its id. */
    public static final class MsgId extends Value implements Comparable<MsgId> {
        public final int date;
        public final int id;

        public MsgId(int date, int id) {
            this.date = date;
            this.id = id;
        }

        static MsgId read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            return new MsgId(r.int31(), r.int31());
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).uint(date).uint(id);
        }

        @Override
        public int compareTo(MsgId other) {
            return date != other.date ? Integer.compare(date, other.date) : Integer.compare(id, other.id);
        }
    }

    public static final class MsgKey extends Value implements Comparable<MsgKey> {
        public final Peer peer;
        public final int date;
        public final int id;

        public MsgKey(Peer peer, int date, int id) {
            this.peer = peer;
            this.date = date;
            this.id = id;
        }

        static MsgKey read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new MsgKey(Peer.read(r), r.int31(), r.int31());
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(3).item(peer).uint(date).uint(id);
        }

        @Override
        public int compareTo(MsgKey other) {
            final int peers = peer.compareTo(other.peer);
            return peers != 0 ? peers : date != other.date ? Integer.compare(date, other.date) : Integer.compare(id, other.id);
        }

        public MsgId within() {
            return new MsgId(date, id);
        }
    }

    /** A replaced version: the message, the version's own date and the hash of its text. */
    public static final class VersionKey extends Value implements Comparable<VersionKey> {
        public final MsgKey message;
        public final int date;
        public final byte[] text;

        VersionKey(MsgKey message, int date, byte[] text) {
            this.message = message;
            this.date = date;
            this.text = text;
        }

        public static VersionKey of(MsgKey message, int date, String text) {
            return new VersionKey(message, date, Arrays.copyOf(sha256(text.getBytes(StandardCharsets.UTF_8)), 16));
        }

        static VersionKey read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new VersionKey(MsgKey.read(r), r.int31(), r.fixed(16));
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(3).item(message).uint(date).bytes(text);
        }

        @Override
        public int compareTo(VersionKey other) {
            final int messages = message.compareTo(other.message);
            return messages != 0 ? messages : date != other.date ? Integer.compare(date, other.date) : compareBytes(text, other.text);
        }
    }

    // --- what a message consists of ---

    public static final int MENTION = 1, HASHTAG = 2, BOT_COMMAND = 3, URL = 4, EMAIL = 5, BOLD = 6, ITALIC = 7, CODE = 8, PRE = 9,
        TEXT_URL = 10, MENTION_NAME = 11, PHONE = 12, STRIKE = 13, BLOCKQUOTE = 14, UNDERLINE = 15, BANK_CARD = 16, SPOILER = 17,
        CUSTOM_EMOJI = 18, FORMATTED_DATE = 19, TON_ADDRESS = 20, CASHTAG = 21;

    public static final class Entity extends Value implements Comparable<Entity> {
        public final int offset;
        public final int length;
        public final int kind;
        public final Long id;
        public final String text;

        public Entity(int offset, int length, int kind, Long id, String text) {
            this.offset = offset;
            this.length = length;
            this.kind = kind;
            this.id = id;
            this.text = text;
        }

        static Entity read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(5);
            final int offset = r.int31(), length = r.int31(), kind = r.code(CASHTAG);
            if (kind == 0) {
                throw new Cbor.Malformed();
            }
            return new Entity(offset, length, kind, r.optional(Cbor.Reader::uint), r.optional(Cbor.Reader::text));
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(5).uint(offset).uint(length).uint(kind).optionalUint(id).optionalText(text);
        }

        @Override
        public int compareTo(Entity other) {
            if (offset != other.offset) {
                return Integer.compare(offset, other.offset);
            }
            if (length != other.length) {
                return Integer.compare(length, other.length);
            }
            if (kind != other.kind) {
                return Integer.compare(kind, other.kind);
            }
            if (id == null || other.id == null) {
                if (id != other.id) {
                    return id == null ? -1 : 1;
                }
            } else if (!id.equals(other.id)) {
                return Long.compareUnsigned(id, other.id);
            }
            if (text == null || other.text == null) {
                return text == other.text ? 0 : text == null ? -1 : 1;
            }
            return compareBytes(text.getBytes(StandardCharsets.UTF_8), other.text.getBytes(StandardCharsets.UTF_8));
        }
    }

    public static final class Text extends Value {
        public final String text;
        public final List<Entity> entities;

        /** Entities that do not fit the text are dropped, the rest is put in order. */
        public Text(String text, Collection<Entity> entities) {
            this.text = new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8); // half of a pair becomes "?"
            final TreeSet<Entity> fitting = new TreeSet<>();
            for (Entity entity : entities) {
                if (entity.offset >= 0 && entity.length > 0 && (long) entity.offset + entity.length <= this.text.length()) {
                    fitting.add(entity);
                }
            }
            this.entities = new ArrayList<>(fitting);
        }

        static Text read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            return new Text(r.text(), r.list(Entity::read));
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).text(text).list(entities);
        }
    }

    public static final class Reply extends Value {
        public final Peer peer;
        public final Long id;
        public final Text quote;

        public Reply(Peer peer, Long id, Text quote) {
            this.peer = peer;
            this.id = id;
            this.quote = quote;
        }

        static Reply read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new Reply(r.optional(Peer::read), r.optional(Cbor.Reader::uint32), r.optional(Text::read));
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(3).optional(peer).optionalUint(id).optional(quote);
        }
    }

    public static final class Forward extends Value {
        public final Peer from;
        public final String name;
        public final int date;
        public final Long id;
        public final String author;

        public Forward(Peer from, String name, int date, Long id, String author) {
            this.from = from;
            this.name = name;
            this.date = date;
            this.id = id;
            this.author = author;
        }

        static Forward read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(5);
            return new Forward(r.optional(Peer::read), r.optional(Cbor.Reader::text), r.int31(), r.optional(Cbor.Reader::uint32), r.optional(Cbor.Reader::text));
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(5).optional(from).optionalText(name).uint(date).optionalUint(id).optionalText(author);
        }
    }

    public static final class Reaction extends Value {
        public static final int EMOJI = 0, CUSTOM = 1, STAR = 2;

        public final int kind;
        public final String emoji;
        public final long custom;
        public final boolean star;
        public final long count;

        private Reaction(int kind, String emoji, long custom, boolean star, long count) {
            this.kind = kind;
            this.emoji = emoji;
            this.custom = custom;
            this.star = star;
            this.count = count;
        }

        public static Reaction emoji(String emoji, int count) {
            return new Reaction(EMOJI, emoji, 0, false, count);
        }

        public static Reaction custom(long document, int count) {
            return new Reaction(CUSTOM, null, document, false, count);
        }

        public static Reaction star(int count) {
            return new Reaction(STAR, null, 0, true, count);
        }

        static Reaction read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2).tuple(2);
            final int kind = r.code(STAR);
            final String emoji = kind == EMOJI ? r.text() : null;
            final long custom = kind == CUSTOM ? r.uint() : 0;
            final boolean star = kind == STAR && r.bool();
            return new Reaction(kind, emoji, custom, star, r.uint32());
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).array(2).uint(kind);
            if (kind == EMOJI) {
                w.text(emoji);
            } else if (kind == CUSTOM) {
                w.uint(custom);
            } else {
                w.bool(star);
            }
            w.uint(count);
        }
    }

    /** What is known of a file without the file. */
    public static final class Media extends Value {
        public int kind;
        public long size;
        public String name;
        public String mime;
        public Long width;
        public Long height;
        public Long durationMs;
        public String title;
        public String performer;
        public boolean spoiler;
        public byte[] preview;
        public byte[] waveform;

        static Media read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(12);
            final Media media = new Media();
            media.kind = r.code(STICKER);
            media.size = r.uint();
            media.name = r.optional(Cbor.Reader::text);
            media.mime = r.optional(Cbor.Reader::text);
            media.width = r.optional(Cbor.Reader::uint32);
            media.height = r.optional(Cbor.Reader::uint32);
            media.durationMs = r.optional(Cbor.Reader::uint);
            media.title = r.optional(Cbor.Reader::text);
            media.performer = r.optional(Cbor.Reader::text);
            media.spoiler = r.bool();
            media.preview = r.optional(Cbor.Reader::bytes);
            media.waveform = r.optional(Cbor.Reader::bytes);
            return media;
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(12).uint(kind).uint(size).optionalText(name).optionalText(mime).optionalUint(width).optionalUint(height);
            w.optionalUint(durationMs).optionalText(title).optionalText(performer).bool(spoiler).optionalBytes(preview).optionalBytes(waveform);
        }
    }

    public static final class Content extends Value {
        public Peer from;
        public Long edited;
        public Long topic;
        public Long group;
        public String author;
        public Long viaBot;
        public Text text = new Text("", new ArrayList<>());
        public String described;
        public Media media;
        public Reply reply;
        public Forward forward;
        public Long views;
        public List<Reaction> reactions = new ArrayList<>();

        static Content read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(13);
            final Content content = new Content();
            content.from = r.optional(Peer::read);
            content.edited = r.optional(Cbor.Reader::uint32);
            content.topic = r.optional(Cbor.Reader::uint32);
            content.group = r.optional(Cbor.Reader::uint);
            content.author = r.optional(Cbor.Reader::text);
            content.viaBot = r.optional(Cbor.Reader::uint);
            content.text = Text.read(r);
            content.described = r.optional(Cbor.Reader::text);
            content.media = r.optional(Media::read);
            content.reply = r.optional(Reply::read);
            content.forward = r.optional(Forward::read);
            content.views = r.optional(Cbor.Reader::uint32);
            content.reactions = r.list(Reaction::read);
            return content;
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(13).optional(from).optionalUint(edited).optionalUint(topic).optionalUint(group).optionalText(author).optionalUint(viaBot);
            w.item(text).optionalText(described).optional(media).optional(reply).optional(forward).optionalUint(views).list(reactions);
        }
    }

    // --- records ---

    /** One of the core's bodies; {@link #number} is its variant. */
    public abstract static class Body extends Value {
        public final int number;

        Body(int number) {
            this.number = number;
        }

        abstract void fields(Cbor.Writer w);

        @Override
        public final void write(Cbor.Writer w) {
            w.array(2).uint(number);
            fields(w);
        }

        public static Body decode(byte[] bytes) throws Cbor.Malformed {
            return Cbor.decode(bytes, Body::read);
        }

        static Body read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            switch (r.code(255)) {
                case 0:
                    return Copy.read(r);
                case 1:
                    return Version.read(r);
                case 2:
                    return EraseMessages.read(r);
                case 3:
                    return EraseVersions.read(r);
                case 4:
                    return EraseMedia.read(r);
                case 5:
                    return OwnClear.read(r);
                case 6:
                    return Seen.read(r);
                case 9:
                    return StoredFile.read(r);
                case 10:
                    return Evict.read(r);
                default:
                    // the core's own bookkeeping (7, 8, 11) never comes as something merged
                    throw new Cbor.Malformed();
            }
        }
    }

    public static final class Copy extends Body {
        public final MsgKey key;
        public final int captured;
        public final int flags;
        public final Content content;

        public Copy(MsgKey key, int captured, int flags, Content content) {
            super(0);
            this.key = key;
            this.captured = captured;
            this.flags = flags;
            this.content = content;
        }

        static Copy read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(4);
            return new Copy(MsgKey.read(r), r.int31(), r.code(255), Content.read(r));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(4).item(key).uint(captured).uint(flags).item(content);
        }
    }

    public static final class Version extends Body {
        public final MsgKey message;
        public final int date;
        public final int captured;
        public final Text text;
        public final Media media;

        public Version(MsgKey message, int date, int captured, Text text, Media media) {
            super(1);
            this.message = message;
            this.date = date;
            this.captured = captured;
            this.text = text;
            this.media = media;
        }

        static Version read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(5);
            return new Version(MsgKey.read(r), r.int31(), r.int31(), Text.read(r), r.optional(Media::read));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(5).item(message).uint(date).uint(captured).item(text).optional(media);
        }

        public VersionKey key() {
            return VersionKey.of(message, date, text.text);
        }
    }

    public static final class EraseMessages extends Body {
        public final Peer peer;
        public final List<MsgId> ids;
        public final Long until;

        public EraseMessages(Peer peer, Collection<MsgId> ids, Long until) {
            super(2);
            this.peer = peer;
            this.ids = sorted(ids);
            this.until = until;
        }

        static EraseMessages read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new EraseMessages(Peer.read(r), r.list(MsgId::read), r.optional(Cbor.Reader::uint32));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(3).item(peer).list(ids).optionalUint(until);
        }
    }

    public static final class EraseVersions extends Body {
        public final Peer peer;
        public final List<VersionKey> keys;
        public final Long until;

        public EraseVersions(Peer peer, Collection<VersionKey> keys, Long until) {
            super(3);
            this.peer = peer;
            this.keys = sorted(keys);
            this.until = until;
        }

        static EraseVersions read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new EraseVersions(Peer.read(r), r.list(VersionKey::read), r.optional(Cbor.Reader::uint32));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(3).item(peer).list(keys).optionalUint(until);
        }
    }

    public static final class EraseMedia extends Body {
        public final Peer peer;
        public final List<MsgId> ids;
        public final List<Integer> kinds;
        public final Long until;

        public EraseMedia(Peer peer, Collection<MsgId> ids, Collection<Integer> kinds, Long until) {
            super(4);
            this.peer = peer;
            this.ids = sorted(ids);
            this.kinds = sorted(kinds);
            this.until = until;
        }

        static EraseMedia read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(4);
            return new EraseMedia(Peer.read(r), r.list(MsgId::read), r.list(kind -> kind.code(STICKER)), r.optional(Cbor.Reader::uint32));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(4).item(peer).list(ids).array(kinds.size());
            for (int kind : kinds) {
                w.uint(kind);
            }
            w.optionalUint(until);
        }
    }

    /** I cleared or left the chat: what vanished there was not deleted by anybody else. */
    public static final class OwnClear extends Body {
        public final Peer peer;
        public final MsgId last;
        public final int at;

        public OwnClear(Peer peer, MsgId last, int at) {
            super(5);
            this.peer = peer;
            this.last = last;
            this.at = at;
        }

        static OwnClear read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new OwnClear(Peer.read(r), MsgId.read(r), r.int31());
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(3).item(peer).item(last).uint(at);
        }
    }

    public static final class Seen extends Body {
        public final Peer peer;
        public final Long root;
        public final MsgId last;

        public Seen(Peer peer, Long root, MsgId last) {
            super(6);
            this.peer = peer;
            this.root = root;
            this.last = last;
        }

        static Seen read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            return new Seen(Peer.read(r), r.optional(Cbor.Reader::uint32), MsgId.read(r));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(3).item(peer).optionalUint(root).item(last);
        }
    }

    /** Whose file it is: of the copy of a message or of one of its versions. */
    public static final class Target extends Value {
        public final MsgKey copy;
        public final VersionKey version;

        private Target(MsgKey copy, VersionKey version) {
            this.copy = copy;
            this.version = version;
        }

        public static Target of(MsgKey copy) {
            return new Target(copy, null);
        }

        public static Target of(VersionKey version) {
            return new Target(null, version);
        }

        public MsgKey message() {
            return copy != null ? copy : version.message;
        }

        public static Target read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            return r.code(1) == 0 ? of(MsgKey.read(r)) : of(VersionKey.read(r));
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).uint(copy != null ? 0 : 1).item(copy != null ? copy : version);
        }
    }

    /** The file of a message is on the server. */
    public static final class StoredFile extends Body {
        public final Target target;
        public final byte[] blob;
        public final long size;
        public final byte[] content;

        public StoredFile(Target target, byte[] blob, long size, byte[] content) {
            super(9);
            this.target = target;
            this.blob = blob;
            this.size = size;
            this.content = content;
        }

        public static StoredFile read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(4);
            return new StoredFile(Target.read(r), r.fixed(16), r.uint(), r.fixed(32));
        }

        @Override
        public void fields(Cbor.Writer w) {
            w.array(4).item(target).bytes(blob).uint(size).bytes(content);
        }
    }

    public static final class Evict extends Body {
        public final List<byte[]> blobs;

        public Evict(List<byte[]> blobs) {
            super(10);
            this.blobs = blobs;
        }

        static Evict read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(1);
            return new Evict(r.list(blob -> blob.fixed(16)));
        }

        @Override
        void fields(Cbor.Writer w) {
            w.array(1).array(blobs.size());
            for (byte[] blob : blobs) {
                w.bytes(blob);
            }
        }
    }

    // --- settings ---

    public static final class SettingKey extends Value {
        public static final int SAVING = 0, GHOST = 1, EXCEPTION = 2, SERVER = 3;
        public static final int SAVE = 0, READ = 1, TYPING = 2;

        public final int group;
        /** Of saving, Ghost Mode, the server, or which exception. */
        public final int item;
        /** The chat of an exception. */
        public final Peer peer;

        private SettingKey(int group, int item, Peer peer) {
            this.group = group;
            this.item = item;
            this.peer = peer;
        }

        public static SettingKey saving(int item) {
            return new SettingKey(SAVING, item, null);
        }

        public static SettingKey ghost(int item) {
            return new SettingKey(GHOST, item, null);
        }

        public static SettingKey exception(Peer peer, int item) {
            return new SettingKey(EXCEPTION, item, peer);
        }

        public static SettingKey server(int item) {
            return new SettingKey(SERVER, item, null);
        }

        static SettingKey read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            final int group = r.code(SERVER);
            if (group == EXCEPTION) {
                r.tuple(2);
                final Peer peer = Peer.read(r);
                return new SettingKey(group, r.code(TYPING), peer);
            }
            return new SettingKey(group, r.code(255), null);
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).uint(group);
            if (group == EXCEPTION) {
                w.array(2).item(peer);
            }
            w.uint(item);
        }
    }

    public static final class Setting extends Value {
        public final SettingKey key;
        /** Null if the value is a text. */
        public final Long number;
        public final String text;

        private Setting(SettingKey key, Long number, String text) {
            this.key = key;
            this.number = number;
            this.text = text;
        }

        public Setting(SettingKey key, long number) {
            this(key, number, null);
        }

        static Setting read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            final SettingKey key = SettingKey.read(r);
            r.tuple(2);
            return r.code(1) == 0 ? new Setting(key, r.uint32(), null) : new Setting(key, null, r.text());
        }

        @Override
        public void write(Cbor.Writer w) {
            w.array(2).item(key).array(2);
            if (text != null) {
                w.uint(1).text(text);
            } else {
                w.uint(0).uint(number);
            }
        }
    }
}
