package org.telegram.tghub.sync;

import java.util.ArrayList;
import java.util.List;

/** What the engine answers ({@code Output} in {@code core/src/engine/types.rs}). */
public final class Output {

    public final List<Event> events = new ArrayList<>();
    public final List<Change> changes;
    public final List<Task> tasks;
    /** Milliseconds, or null. */
    public final Long wake;
    /** Records that wait to be sent. */
    public final long queued;

    private Output(Cbor.Reader r) throws Cbor.Malformed {
        r.tuple(5);
        final int count = r.array();
        for (int i = 0; i < count; i++) {
            final int start = r.position();
            r.skip();
            Event event;
            try {
                event = Event.decode(r.since(start));
            } catch (Cbor.Malformed e) {
                // e.g. a date of another device that Telegram cannot have: that one thing is left out
                event = new Event(Event.UNKNOWN);
            }
            events.add(event);
        }
        changes = r.list(Change::new);
        tasks = r.list(Task::new);
        wake = r.optional(Cbor.Reader::uint);
        queued = r.uint32();
    }

    public static Output decode(byte[] bytes) throws Cbor.Malformed {
        return Cbor.decode(bytes, Output::new);
    }

    /** A row to be saved, or deleted if the value is null. */
    public static final class Change {
        public static final int PLAIN = 0, SECRET = 1, LAZY = 2;

        public final byte[] key;
        public final byte[] value;
        public final int kind;

        private Change(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            key = r.bytes();
            value = r.optional(Cbor.Reader::bytes);
            kind = r.code(LAZY);
        }
    }

    public static final class Task {
        public static final int SEND = 0, LOAD = 1, READ = 2;

        public final long id;
        public final Long replaces;
        public final int action;

        /** Send. */
        public byte[] body;
        public long timeout;
        /** Load. */
        public List<byte[]> keys;
        /** Read; upload null: the file being downloaded. */
        public Records.Target upload;
        public byte[] blob;
        public long offset;
        public int length;

        private Task(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(3);
            id = r.uint();
            replaces = r.optional(Cbor.Reader::uint);
            r.tuple(2);
            action = r.code(READ);
            switch (action) {
                case SEND:
                    r.tuple(2);
                    body = r.bytes();
                    timeout = r.uint32();
                    break;
                case LOAD:
                    keys = r.list(Cbor.Reader::bytes);
                    break;
                default:
                    r.tuple(4);
                    upload = r.optional(Records.Target::read);
                    blob = r.fixed(16);
                    offset = r.uint();
                    length = r.int31();
                    break;
            }
        }
    }

    public static final class Device {
        public final byte[] id;
        public final Session session;
        public final long joined;
        public final boolean connected;
        public final boolean current;
        /** It is to be disconnected, but the server has not taken that yet. */
        public final boolean pending;

        private Device(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(6);
            id = r.fixed(16);
            session = Session.read(r);
            joined = r.uint();
            connected = r.bool();
            current = r.bool();
            pending = r.bool();
        }
    }

    public static final class Usage {
        public final long blobs;
        public final long text;
        public final long user;
        public final Long userLimit;

        private Usage(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(4);
            blobs = r.uint();
            text = r.uint();
            user = r.uint();
            userLimit = r.optional(Cbor.Reader::uint);
        }
    }

    /** One event: {@link #kind} says which fields are filled in. */
    public static final class Event {
        public static final int UNKNOWN = -1;
        public static final int MERGED = 0, SETTING = 1, HIDDEN = 2, REPORTED = 3, SHOWN = 4, GONE = 5, ERASED = 6, RETURNED = 7;
        public static final int SYNCED = 10, DEVICES = 11, REMOVED = 12, MEMBER = 13, DELETED_AFTER = 14, DISTRUSTED = 15,
            RECOVERY = 16;
        public static final int CODE = 20, ASKS = 21, PAIRED = 22, PAIRING_FAILED = 23;
        public static final int UPLOADED = 30, PART = 31, DOWNLOADED = 32, FILE_FAILED = 33, MISSING = 34, USAGE = 35;
        public static final int WARNING = 40, STOPPED = 41;

        // Lost
        public static final int LOST_MESSAGE = 0, LOST_FILE = 1, LOST_SEEN = 2, LOST_SETTING = 3;
        // PairingFailure
        public static final int FAILED_CODE = 0, FAILED_TIMEOUT = 1, FAILED_REFUSED = 2, FAILED_SUSPICIOUS = 3, FAILED_FULL = 4;
        // FileFailure
        public static final int FILE_GONE = 0, FILE_WRONG = 1, FILE_UNREADABLE = 2;
        // Warning
        public static final int WARN_SERVER = 0, WARN_RESTORED = 1, WARN_MOVED = 2, WARN_NO_ROOM = 3, WARN_DENIED = 4, WARN_INVITE_GONE = 5,
            WARN_WITHHELD = 6, WARN_SILENT = 7, WARN_NOT_UNDERSTOOD = 8, WARN_NOT_REMOVED = 9, WARN_NO_SNAPSHOT = 10, WARN_CLOCK = 11,
            WARN_UNREADABLE = 12, WARN_STILL_COUNTS = 13, WARN_CONTRADICTS = 14, WARN_LEFT_OUT = 15, WARN_UNSENT = 16, WARN_NOT_CONNECTED = 17,
            WARN_ALSO_REMOVED = 18, WARN_NOTHING_SINCE = 19;
        // RecoveryChange
        public static final int KEY_SET = 0, KEY_REPLACED = 1, KEY_DROPPED = 2, KEY_VOID = 3;
        // Stop
        public static final int STOP_LEFT = 0, STOP_REMOVED = 1, STOP_FORK = 2, STOP_LOG_FORK = 3, STOP_ROLLBACK = 4, STOP_LOG_LOST = 5,
            STOP_DAMAGED = 7;

        public final int kind;
        /** The event itself, to be kept: see {@link #decode}. */
        public byte[] encoded;
        /** Which of {@code Lost}, of the failures, of the warnings, of the changes, of the stops; the number of days. */
        public int reason = -1;
        public Records.Body body;
        public Records.Setting setting;
        public Records.SettingKey settingKey;
        public Records.MsgKey message;
        public Records.Target target;
        public Records.Peer peer;
        public Long root;
        public Records.StoredFile file;
        public List<Device> devices;
        /** Of the devices a warning or a stop is about, or where it came from; empty if it is about none. */
        public List<byte[]> about = new ArrayList<>();
        public Session session;
        public Usage usage;
        /** The id of a device, the key of the person, the next page, the id of a file: as the kind says. */
        public byte[] bytes;
        public byte[] data;
        /** Of a part; how many records were not sent; which limit or refusal. */
        public long offset;
        /** A code, an address. Neither goes into a log. */
        public String text;
        /** Milliseconds, or null. */
        public Long time;

        private Event(int kind) {
            this.kind = kind;
        }

        public static Event decode(byte[] encoded) throws Cbor.Malformed {
            final Event event = Cbor.decode(encoded, Event::read);
            event.encoded = encoded;
            return event;
        }

        private static Event read(Cbor.Reader r) throws Cbor.Malformed {
            r.tuple(2);
            final Event e = new Event(r.code(STOPPED));
            switch (e.kind) {
                case MERGED:
                case ERASED:
                case RETURNED:
                case MISSING:
                    r.tuple(2).code(1); // the scope
                    e.body = Records.Body.read(r);
                    break;
                case SETTING:
                    e.setting = Records.Setting.read(r);
                    break;
                case HIDDEN:
                    e.message = Records.MsgKey.read(r);
                    break;
                case REPORTED:
                    r.tuple(2);
                    e.bytes = r.fixed(16);
                    r.skip();
                    break;
                case SHOWN:
                    e.bytes = r.optional(Cbor.Reader::bytes);
                    break;
                case GONE:
                    r.tuple(3).code(1);
                    r.tuple(2);
                    e.reason = r.code(LOST_SETTING);
                    if (e.reason == LOST_MESSAGE || e.reason == LOST_FILE) {
                        e.target = Records.Target.read(r);
                    } else if (e.reason == LOST_SEEN) {
                        r.tuple(2);
                        e.peer = Records.Peer.read(r);
                        e.root = r.optional(Cbor.Reader::uint32);
                    } else {
                        e.settingKey = Records.SettingKey.read(r);
                    }
                    e.about = r.list(id -> id.fixed(16));
                    break;
                case SYNCED:
                case PAIRED:
                    r.tuple(0);
                    break;
                case DEVICES:
                    r.tuple(2).tuple(2);
                    r.uint();
                    r.fixed(32);
                    e.devices = r.list(Device::new);
                    break;
                case REMOVED:
                    r.tuple(3);
                    e.bytes = r.fixed(16);
                    e.about = r.list(id -> id.fixed(16)); // who has done it
                    e.reason = r.bool() ? 1 : 0; // because its Telegram session has ended, they say
                    break;
                case DISTRUSTED:
                    r.tuple(2);
                    e.bytes = r.fixed(16);
                    r.skip();
                    break;
                case RECOVERY:
                    r.tuple(2);
                    e.reason = r.code(KEY_VOID);
                    e.about = r.list(id -> id.fixed(16));
                    break;
                case MEMBER:
                    e.bytes = r.fixed(32);
                    break;
                case DELETED_AFTER:
                    if (!r.none()) {
                        e.reason = r.int31();
                    }
                    break;
                case CODE:
                    r.tuple(2);
                    e.text = r.text();
                    e.time = r.uint();
                    break;
                case ASKS:
                    e.session = Session.read(r);
                    break;
                case PAIRING_FAILED:
                    e.reason = r.code(FAILED_FULL);
                    break;
                case UPLOADED:
                case DOWNLOADED:
                    e.file = Records.StoredFile.read(r);
                    break;
                case PART:
                    r.tuple(3);
                    e.bytes = r.fixed(16);
                    e.offset = r.uint();
                    e.data = r.bytes();
                    break;
                case FILE_FAILED:
                    r.tuple(2);
                    e.target = Records.Target.read(r);
                    e.reason = r.code(FILE_UNREADABLE);
                    break;
                case USAGE:
                    e.usage = new Usage(r);
                    break;
                case WARNING:
                    r.tuple(2);
                    e.reason = r.code(WARN_NOTHING_SINCE);
                    if (e.reason == WARN_RESTORED) {
                        e.time = r.optional(Cbor.Reader::uint);
                    } else if (e.reason == WARN_MOVED) {
                        e.text = r.text();
                    } else if (e.reason == WARN_UNSENT) {
                        e.offset = r.uint32();
                    } else if (e.reason == WARN_NO_ROOM || e.reason == WARN_DENIED) {
                        e.offset = r.code(255);
                    } else if (e.reason == WARN_CONTRADICTS) {
                        r.tuple(2);
                        e.about.add(r.fixed(16)); // whose log
                        e.about.add(r.fixed(16)); // who says so
                    } else if (e.reason == WARN_WITHHELD || e.reason == WARN_SILENT || e.reason == WARN_NOT_UNDERSTOOD || e.reason == WARN_NOT_REMOVED
                        || e.reason == WARN_UNREADABLE || e.reason == WARN_STILL_COUNTS || e.reason == WARN_NOTHING_SINCE) {
                        e.about.add(r.fixed(16));
                    } else if (e.reason == WARN_LEFT_OUT || e.reason == WARN_ALSO_REMOVED) {
                        e.about = r.list(id -> id.fixed(16));
                    } else {
                        r.skip();
                    }
                    break;
                case STOPPED:
                    r.tuple(2);
                    e.reason = r.code(STOP_DAMAGED);
                    if (e.reason == STOP_LOG_FORK) {
                        e.about.add(r.fixed(16));
                    } else {
                        r.skip();
                    }
                    break;
                default:
                    throw new Cbor.Malformed();
            }
            return e;
        }
    }
}
