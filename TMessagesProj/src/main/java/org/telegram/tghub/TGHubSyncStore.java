package org.telegram.tghub;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.telegram.tghub.sync.Cbor;
import org.telegram.tghub.sync.Command;
import org.telegram.tghub.sync.Output;
import org.telegram.tghub.sync.Records;
import org.telegram.tghub.sync.Translator;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What TGHub Sync keeps in the history's database {@code tghub.db}: the rows of its engine, what waits to be passed to
 * it, which files are on the server; and how records of the user's other devices change the saved messages. Without a
 * connection all of its tables are empty, but for the note that terms wait to be confirmed ({@link #agePaused}).
 *
 * <p>Columns of {@code deleted} and {@code edits}: {@code received}, saved by another device only; {@code passed},
 * whether the engine has it (0 not yet, 1 yes, 2 never); {@code hidden}, not shown but kept, because another device has
 * erased it (1) or cleared the chat (2), or because the others know nothing of it any more (3); -1 and -2, the same under
 * a former connection, until the new one has said what it knows ({@link #attempt}); {@code gone_at}, since when
 * that is so, 0 if it is not: it stays until the user decides; {@code gone_by}, the ids of the devices it may have come
 * from, one after another; {@code media_hidden}, 1 or 3, the same for the file alone; {@code upload}, the file (0 to do,
 * -1 to do though it was done, -2 also if the server should have it, {@link #WHOLE}, 1 with the engine, 2 done or never); {@code fetched}, the file has come from the
 * server; {@code words}, what stands before the text in place of a medium without a file; {@code viewed}, 2 if another device
 * has told the sender; {@code captured}, when it was saved first, as all devices
 * together know it: null, as {@code saved_at} says. A version that is received and never passed is the text another device
 * has for a message saved here with a different one: see {@link #otherText}.
 */
final class TGHubSyncStore {

    static final int TO_PASS = 0, PASSED = 1, NEVER = 2;
    /** The file has come late: to be uploaded, also in place of a smaller one on the server, for that was not the whole. */
    static final int WHOLE = -3;
    static final int ERASED = 1, CLEARED = 2, GONE = 3;
    /** Of a file on the server: just heard of, being downloaded, done with, failed, only if the user wants it. */
    static final int KNOWN = 0, LOADING = 1, LOADED = 2, FAILED = 3, ON_DEMAND = 4,
        /** What is known of it is to be told once more: the user has brought it back, and it is not on this device. */
        TO_TELL = 5;

    /** The most of these in one record, which must stay below 3 KiB. */
    private static final int MESSAGES = 250, VERSIONS = 50;

    /** What the settings and the chats of the account say. No database behind it: it is asked inside a transaction. */
    interface Policy {
        long self();

        int now();

        int chatType(long dialogId);

        /** Whether nothing may be forwarded from the chat; also if that cannot be found out. Null: known later, then it is passed again. */
        Boolean isProtected(long dialogId);

        boolean keepsDeleted(long dialogId);

        boolean keepsEdits(long dialogId);

        int retentionDays(int chatType);

        /** Ids for media Telegram does not know. */
        Translator.Ids ids();
    }

    private final TGHubHistoryStore history;

    /** Since {@link #takeChanges}: the chats that look different now, and the messages that are not shown any more. */
    private HashMap<Long, HashSet<Integer>> changes = new HashMap<>();
    /** Files of rows that went in this transaction: deleted once it has succeeded. */
    private final ArrayList<String> files = new ArrayList<>();

    TGHubSyncStore(TGHubHistoryStore history) {
        this.history = history;
    }

    static void createTables(SQLiteDatabase db) {
        for (String table : new String[]{"deleted", "edits"}) {
            for (String column : new String[]{"received", "passed", "hidden", "media_hidden", "upload", "fetched", "gone_at"}) {
                TGHubHistoryStore.addColumn(db, table, column, "INTEGER NOT NULL DEFAULT 0");
            }
            db.execSQL("CREATE INDEX " + table + "_passed ON " + table + "(passed) WHERE passed = 0");
            db.execSQL("CREATE INDEX " + table + "_gone ON " + table + "(gone_at) WHERE gone_at > 0");
            db.execSQL("CREATE INDEX " + table + "_upload ON " + table + "(upload) WHERE upload < 2 AND media_path IS NOT NULL");
        }
        TGHubHistoryStore.addColumn(db, "deleted", "kept", "INTEGER NOT NULL DEFAULT 0"); // "Оставить у себя"
        db.execSQL("CREATE TABLE sync_rows (key BLOB PRIMARY KEY, value BLOB NOT NULL, class INTEGER NOT NULL) WITHOUT ROWID");
        db.execSQL("CREATE TABLE sync_state (name TEXT PRIMARY KEY, value BLOB NOT NULL)");
        db.execSQL("CREATE TABLE sync_outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, command BLOB NOT NULL)");
        db.execSQL("CREATE TABLE sync_files (target BLOB PRIMARY KEY, blob BLOB NOT NULL, file BLOB NOT NULL, state INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX sync_files_blob ON sync_files(blob)");
        db.execSQL("CREATE TABLE sync_local (target BLOB PRIMARY KEY)"); // erased "Только на этом": it does not come back
        db.execSQL("CREATE TABLE sync_seen (mark TEXT PRIMARY KEY, id INTEGER NOT NULL)"); // the marks all devices know
    }

    static void addDevices(SQLiteDatabase db) {
        for (String table : new String[]{"deleted", "edits"}) {
            TGHubHistoryStore.addColumn(db, table, "gone_by", "BLOB");
            db.execSQL("CREATE INDEX " + table + "_file_gone ON " + table + "(media_hidden) WHERE media_hidden = " + GONE);
        }
        for (String table : new String[]{"deleted", "edits"}) {
            db.execSQL("CREATE INDEX " + table + "_hidden ON " + table + "(hidden) WHERE hidden <> 0");
            db.execSQL("CREATE INDEX " + table + "_file_erased ON " + table + "(media_hidden) WHERE media_hidden = " + ERASED);
        }
        TGHubHistoryStore.addColumn(db, "deleted", "words", "TEXT");
    }

    /** To be done once all has come, see {@link #addTimes}; the first also whenever more is kept than before. */
    static final String WIDENED = "widened", SKIP_TO_TELL = "skip_to_tell";

    /**
     * Media is erased up to a moment. When something was saved first, another device may have told long ago, and it was not
     * noted then: a device that is connected asks for all of it once. It also tells once which media is not saved.
     */
    static void addTimes(SQLiteDatabase db) {
        for (String table : new String[]{"deleted", "edits"}) {
            TGHubHistoryStore.addColumn(db, table, "captured", "INTEGER");
        }
        for (String name : new String[]{WIDENED, SKIP_TO_TELL}) {
            db.execSQL("INSERT OR IGNORE INTO sync_state(name, value) SELECT '" + name + "', x'01' WHERE EXISTS(SELECT 1 FROM sync_state WHERE name = 'server') AND NOT EXISTS(SELECT 1 FROM sync_state WHERE name = '" + PENDING + "')");
        }
    }

    SQLiteDatabase db() {
        return history.db();
    }

    // --- transactions ---

    void begin() {
        files.clear();
        db().beginTransaction();
    }

    /** Throws if it could not be saved: then nothing has changed. */
    void commit() {
        db().setTransactionSuccessful();
        db().endTransaction();
        for (String path : files) {
            new File(path).delete();
        }
        files.clear();
    }

    void rollback() {
        files.clear();
        changes = new HashMap<>();
        if (db().inTransaction()) {
            db().endTransaction();
        }
    }

    HashMap<Long, HashSet<Integer>> takeChanges() {
        final HashMap<Long, HashSet<Integer>> result = changes;
        changes = new HashMap<>();
        return result;
    }

    private HashSet<Integer> changed(long dialogId) {
        HashSet<Integer> gone = changes.get(dialogId);
        if (gone == null) {
            changes.put(dialogId, gone = new HashSet<>());
        }
        return gone;
    }

    // --- the engine's rows ---

    interface Rows {
        /** Null: the secret cannot be opened any more. */
        byte[] open(byte[] key, byte[] wrapped) throws Exception;

        void row(byte[] key, byte[] value);
    }

    /** All rows the engine needs at its start. Returns false if a secret is lost. */
    boolean loadRows(Rows rows) throws Exception {
        try (Cursor cursor = db().rawQuery("SELECT key, value, class FROM sync_rows WHERE class <> " + Output.Change.LAZY, null)) {
            while (cursor.moveToNext()) {
                final byte[] key = cursor.getBlob(0);
                byte[] value = cursor.getBlob(1);
                if (cursor.getInt(2) == Output.Change.SECRET) {
                    value = rows.open(key, value);
                    if (value == null) {
                        return false;
                    }
                }
                rows.row(key, value);
            }
        }
        return true;
    }

    void saveRow(byte[] key, byte[] value, int kind) {
        if (value == null) {
            db().execSQL("DELETE FROM sync_rows WHERE key = ?", new Object[]{key});
        } else {
            db().execSQL("INSERT OR REPLACE INTO sync_rows(key, value, class) VALUES(?, ?, ?)", new Object[]{key, value, kind});
        }
    }

    byte[] row(byte[] key) {
        return blob("SELECT value FROM sync_rows WHERE key = x'" + hex(key) + "'");
    }

    // --- state ---

    byte[] state(String name) {
        return blob("SELECT value FROM sync_state WHERE name = '" + name + "'");
    }

    /** Of all whose name begins so. */
    ArrayList<byte[]> states(String prefix) {
        final ArrayList<byte[]> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT value FROM sync_state WHERE substr(name, 1, " + prefix.length() + ") = '" + prefix + "'", null)) {
            while (cursor.moveToNext()) {
                result.add(cursor.getBlob(0));
            }
        }
        return result;
    }

    void setState(String name, byte[] value) {
        if (value == null) {
            db().execSQL("DELETE FROM sync_state WHERE name = ?", new Object[]{name});
        } else {
            db().execSQL("INSERT OR REPLACE INTO sync_state(name, value) VALUES(?, ?)", new Object[]{name, value});
        }
    }

    /** Whether this account has a space, or is about to: only then is anything written down for Sync. */
    boolean connected() {
        return state("server") != null;
    }

    /** Which way the space is being entered, until it is. */
    static final String PENDING = "pending";
    /** What the connection was before the present attempt: only one this device was removed from. */
    private static final String FORMER = "former_";
    /** Nothing is deleted by its age until the user has confirmed the terms. Outlives the connection. */
    private static final String AGE = "age_paused";
    /** The user has been told how much goes when this device leaves, and wants it so. */
    static final String DELETE_ERASED = "delete_erased";

    /** When this device was connected, in seconds by the clock of {@code captured}. */
    private static final String SINCE = "since";

    /**
     * This device is connected, or the application starts with a connection. What others had deleted before the first of
     * these moments counts as seen, whenever it comes: their archives may take long. One connected by an earlier build,
     * which did not note it, takes its first start with this one: that build had counted such archives as unseen.
     */
    void connectedAt(int now) {
        if (state(SINCE) == null) {
            if (state(PENDING) == null) {
                db().execSQL("UPDATE deleted SET unseen = NULL WHERE unseen = 1 AND received = 1");
            }
            setState(SINCE, String.valueOf(now).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
    }

    private boolean savedSince(int captured) {
        final byte[] since = state(SINCE);
        return since != null && captured >= Integer.parseInt(new String(since, java.nio.charset.StandardCharsets.US_ASCII));
    }

    /**
     * Another connection is tried. Nothing saved changes by that: what other devices had erased stays hidden, but waits
     * for what the new connection says of it. See {@link #giveUp}, {@link #own}, {@link #showUnnamed}.
     */
    void attempt() {
        if (state(PENDING) != null) {
            giveUp();
        }
        if (connected()) {
            db().execSQL("INSERT OR REPLACE INTO sync_state(name, value) SELECT '" + FORMER + "' || name, value FROM sync_state WHERE name <> '" + AGE + "'");
        }
        db().execSQL("DELETE FROM sync_state WHERE name <> '" + AGE + "' AND substr(name, 1, " + FORMER.length() + ") <> '" + FORMER + "'");
        clear();
        for (String table : new String[]{"deleted", "edits"}) {
            db().execSQL("UPDATE " + table + " SET hidden = -hidden WHERE hidden IN(" + ERASED + ", " + CLEARED + ") AND gone_at = 0");
            db().execSQL("UPDATE " + table + " SET media_hidden = -media_hidden WHERE media_hidden = " + ERASED);
        }
    }

    /** It has come to nothing: all is as it was before. */
    void giveUp() {
        db().execSQL("DELETE FROM sync_state WHERE name <> '" + AGE + "' AND substr(name, 1, " + FORMER.length() + ") <> '" + FORMER + "'");
        db().execSQL("UPDATE sync_state SET name = substr(name, " + (FORMER.length() + 1) + ") WHERE name <> '" + AGE + "'");
        clear();
        for (String table : new String[]{"deleted", "edits"}) {
            db().execSQL("UPDATE " + table + " SET hidden = -hidden WHERE hidden < 0");
            db().execSQL("UPDATE " + table + " SET media_hidden = -media_hidden WHERE media_hidden < 0");
        }
    }

    /** It has succeeded: there is no way back to the former one. */
    void entered() {
        db().execSQL("DELETE FROM sync_state WHERE substr(name, 1, " + FORMER.length() + ") = '" + FORMER + "'");
    }

    /** The engine's rows and all that only makes sense with them. */
    private void clear() {
        for (String table : new String[]{"sync_rows", "sync_outbox", "sync_files", "sync_seen"}) {
            db().execSQL("DELETE FROM " + table);
        }
        for (String table : new String[]{"deleted", "edits"}) {
            db().execSQL("UPDATE " + table + " SET passed = 0, upload = CASE upload WHEN " + WHOLE + " THEN upload ELSE 0 END WHERE gone_at = 0 AND NOT (" + OTHER_TEXT + ")");
            db().execSQL("UPDATE " + table + " SET captured = NULL WHERE captured IS NOT NULL"); // what the others knew of it
        }
    }

    /** A space of its own begins: everything here is this device's. What it was not to show for others' sake is shown. */
    void own() {
        show("<> 0");
        for (String table : new String[]{"deleted", "edits"}) {
            db().execSQL("UPDATE " + table + " SET received = 0 WHERE NOT (" + OTHER_TEXT + ")");
        }
    }

    /** All that the space knows has been read. What a former one had called erased, and this one has not, is shown again. */
    void showUnnamed() {
        show("< 0");
    }

    private void show(String which) {
        for (String table : new String[]{"deleted", "edits"}) {
            final String row = "hidden " + which + " AND gone_at = 0", file = "media_hidden " + which + " AND media_hidden <> " + GONE;
            try (Cursor cursor = db().rawQuery("SELECT DISTINCT dialog_id FROM " + table + " WHERE " + row + " OR " + file, null)) {
                while (cursor.moveToNext()) {
                    changed(cursor.getLong(0));
                }
            }
            db().execSQL("UPDATE " + table + " SET hidden = 0 WHERE " + row);
            db().execSQL("UPDATE " + table + " SET media_hidden = 0 WHERE " + file);
        }
    }

    /**
     * Sync has ended, and the user did not want it: it was perhaps a thief. Nothing is deleted, and what others had erased
     * or cleared is shown again. {@code own}: there is no way back, so all of it counts as this device's from now on. What
     * a device that is not trusted had written still waits for the user, here and in {@link #left}.
     */
    void ended(boolean own) {
        showErased();
        if (own) {
            own();
        }
        db().execSQL("DELETE FROM sync_state WHERE name <> '" + AGE + "'");
        clear();
    }

    void showErased() {
        show("<> 0");
    }

    /**
     * The user has disconnected this device: all that is left is its own. What other devices had erased goes for good if
     * the user has agreed to that ({@link #DELETE_ERASED}); otherwise it is shown again.
     */
    void left() {
        final boolean delete = state(DELETE_ERASED) != null;
        show("< 0"); // nobody has called that erased yet
        if (!delete) {
            showErased();
        }
        for (String table : new String[]{"deleted", "edits"}) {
            remove(table, "hidden <> 0 AND gone_at = 0", null, false);
            removeMedia(table, "media_hidden = " + ERASED, null);
            db().execSQL("UPDATE " + table + " SET received = 0 WHERE NOT (" + OTHER_TEXT + ")");
        }
        db().execSQL("DELETE FROM sync_local");
        db().execSQL("DELETE FROM sync_state WHERE name <> '" + AGE + "'");
        clear();
    }

    /** What {@link #left} would delete: messages, versions and files that other devices have erased. */
    int erasedCount() {
        int count = 0;
        for (String table : new String[]{"deleted", "edits"}) {
            count += number("SELECT COUNT(*) FROM " + table + " WHERE hidden <> 0 AND hidden > 0 AND gone_at = 0"); // by the index
            count += number("SELECT COUNT(*) FROM " + table + " WHERE media_hidden = " + ERASED + " AND hidden = 0");
        }
        return count;
    }

    /** Whether nothing may be deleted by its age now. */
    boolean agePaused() {
        return state(AGE) != null;
    }

    void pauseAge(boolean pause) {
        setState(AGE, pause ? new byte[]{1} : null);
    }

    /** What the others know nothing of any more: a disconnected device had written it. */
    int goneCount() {
        return (int) number("SELECT (SELECT COUNT(*) FROM deleted WHERE " + ANY_GONE + ") + (SELECT COUNT(*) FROM edits WHERE " + ANY_GONE + ")");
    }

    /** The devices it may have come from. */
    ArrayList<byte[]> goneBy() {
        final TreeMap<String, byte[]> result = new TreeMap<>();
        for (String table : new String[]{"deleted", "edits"}) {
            try (Cursor cursor = db().rawQuery("SELECT DISTINCT gone_by FROM " + table + " WHERE gone_by IS NOT NULL AND (" + ANY_GONE + ")", null)) {
                while (cursor.moveToNext()) {
                    final ArrayList<byte[]> ids = new ArrayList<>();
                    split(cursor.getBlob(0), ids);
                    for (byte[] id : ids) {
                        result.put(hex(id), id);
                    }
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    private static final String FILE_GONE = "media_hidden = " + GONE, ANY_GONE = "gone_at > 0 OR " + FILE_GONE;

    /** One of them, as the user sees it before deciding. */
    static final class Hidden {
        /** The text of another device can be of any length. */
        static final int LENGTH = 300;

        String table;
        long row;
        long dialogId;
        int mid;
        long goneAt;
        /** Of the message, in seconds. */
        int date;
        String text = "";
        boolean media;
        final ArrayList<byte[]> by = new ArrayList<>();

        /** The same record and not another one that has got its place since. */
        private String only() {
            return "rowid = " + row + " AND dialog_id = " + dialogId + " AND mid = " + mid + " AND gone_at = " + goneAt;
        }
    }

    /** The newest {@code limit} of {@link #goneCount}. Nothing changes by looking at them. */
    ArrayList<Hidden> hidden(int limit) {
        final ArrayList<Hidden> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT 'deleted', rowid, COALESCE(date, saved_at) AS day FROM deleted WHERE " + ANY_GONE + " UNION ALL SELECT 'edits', rowid, saved_at FROM edits WHERE " + ANY_GONE + " ORDER BY day DESC LIMIT " + limit, null)) {
            while (cursor.moveToNext()) {
                final Hidden item = new Hidden();
                item.table = cursor.getString(0);
                item.row = cursor.getLong(1);
                item.date = cursor.getInt(2);
                result.add(item);
            }
        }
        for (Iterator<Hidden> i = result.iterator(); i.hasNext(); ) {
            final Hidden item = i.next();
            try (Cursor cursor = db().rawQuery("SELECT dialog_id, mid, gone_at, gone_by, data, media_kind <> " + TGHubHistoryStore.KIND_TEXT + " OR " + FILE_GONE + " FROM " + item.table + " WHERE rowid = " + item.row + " AND (" + ANY_GONE + ")", null)) {
                if (!cursor.moveToNext()) {
                    i.remove(); // decided meanwhile
                    continue;
                }
                item.dialogId = cursor.getLong(0);
                item.mid = cursor.getInt(1);
                item.goneAt = cursor.getLong(2);
                split(cursor.isNull(3) ? null : cursor.getBlob(3), item.by);
                item.media = cursor.getInt(5) != 0;
                final TLRPC.Message message = message(item.dialogId, cursor.getBlob(4));
                if (message != null) { // what cannot be read can still be deleted
                    item.date = message.date;
                    item.text = shorten(message.message == null ? "" : message.message);
                }
            }
        }
        Collections.sort(result, (a, b) -> Integer.compare(b.date, a.date)); // of a version only the time it was saved was known before
        return result;
    }

    private static String shorten(String text) {
        if (text.length() <= Hidden.LENGTH) {
            return text;
        }
        return text.substring(0, Hidden.LENGTH - (Character.isHighSurrogate(text.charAt(Hidden.LENGTH - 1)) ? 1 : 0)) + "…";
    }

    private static void split(byte[] ids, List<byte[]> into) {
        for (int i = 0; ids != null && i + 16 <= ids.length; i += 16) {
            into.add(java.util.Arrays.copyOfRange(ids, i, i + 16));
        }
    }

    private ArrayList<Medium> goneMedia(String table, String only) {
        final ArrayList<Long> rows = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT rowid FROM " + table + " WHERE media_kind <> " + TGHubHistoryStore.KIND_TEXT + " AND (" + ANY_GONE + ") AND " + only, null)) {
            while (cursor.moveToNext()) {
                rows.add(cursor.getLong(0));
            }
        }
        final ArrayList<Medium> result = new ArrayList<>();
        for (long row : rows) {
            final Medium medium = medium(table, row);
            if (medium != null) {
                result.add(medium);
            }
        }
        return result;
    }

    private void forgetFile(Records.Target target) {
        db().execSQL("DELETE FROM sync_files WHERE target = ?", new Object[]{Cbor.encode(target)});
    }

    /** The user does not agree with that: it is shown again and passed on as this device's own. */
    void takeBack() {
        for (String table : new String[]{"deleted", "edits"}) {
            takeBack(table, "1");
        }
    }

    void takeBack(Hidden item) {
        takeBack(item.table, item.only());
    }

    private void takeBack(String table, String only) {
        try (Cursor cursor = db().rawQuery("SELECT DISTINCT dialog_id FROM " + table + " WHERE (" + ANY_GONE + ") AND " + only, null)) {
            while (cursor.moveToNext()) {
                changed(cursor.getLong(0));
            }
        }
        for (Medium medium : goneMedia(table, only)) {
            if (medium.path != null) {
                forgetFile(medium.target); // it is uploaded anew
            } else {
                setFileState(medium.target, TO_TELL);
            }
        }
        db().execSQL("UPDATE " + table + " SET media_hidden = CASE media_hidden WHEN " + GONE + " THEN 0 ELSE media_hidden END, fetched = 0, upload = CASE WHEN media_path IS NULL THEN 2 ELSE -2 END WHERE (" + ANY_GONE + ") AND " + only);
        // The other text for a message only stands beside it: it is never passed on
        db().execSQL("UPDATE " + table + " SET received = 0, passed = 0 WHERE gone_at > 0 AND NOT (" + OTHER_TEXT + ") AND " + only);
        db().execSQL("UPDATE " + table + " SET hidden = CASE hidden WHEN " + GONE + " THEN 0 ELSE hidden END, gone_at = 0, gone_by = NULL WHERE (gone_at > 0 OR gone_by IS NOT NULL) AND " + only);
    }

    /** The user agrees: it goes for good, with its files. */
    void deleteGone() {
        for (String table : new String[]{"deleted", "edits"}) {
            deleteGone(table, "1");
        }
    }

    void deleteGone(Hidden item) {
        deleteGone(item.table, item.only());
    }

    private void deleteGone(String table, String only) {
        for (Medium medium : goneMedia(table, only)) {
            forgetFile(medium.target);
            changed(medium.dialogId);
        }
        remove(table, "gone_at > 0 AND " + only, null, false);
        final String file = FILE_GONE + " AND " + only;
        dropFiles(table, file, null);
        db().execSQL("UPDATE " + table + " SET media_path = NULL, media_size = 0, fetched = 0, upload = 2, media_hidden = 0, gone_by = NULL WHERE " + file);
    }

    // --- what this device passes on ---

    void post(byte[] command) {
        db().execSQL("INSERT INTO sync_outbox(command) VALUES(?)", new Object[]{command});
    }

    /** Not what waits for the word of a new connection, nor for the user's. */
    private static final String MAY_PASS = "hidden >= 0 AND gone_at = 0";

    /** Something to be passed. */
    static final class Waiting {
        /** Null: it cannot be passed at all. */
        byte[] command;
        private String done;
        private String never;
    }

    /** The next that wait: erasures, settings and marks first, in their order, then saved messages and versions. */
    ArrayList<Waiting> waiting(int limit, Policy policy) {
        final ArrayList<Waiting> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT id, command FROM sync_outbox ORDER BY id LIMIT " + limit, null)) {
            while (cursor.moveToNext()) {
                final Waiting item = new Waiting();
                item.command = cursor.getBlob(1);
                item.done = item.never = "DELETE FROM sync_outbox WHERE id = " + cursor.getLong(0);
                result.add(item);
            }
        }
        if (result.size() < limit) {
            try (Cursor cursor = db().rawQuery("SELECT rowid, dialog_id, saved_at, burned, is_deleted, viewed, kept, data, words FROM deleted WHERE passed = 0 AND " + MAY_PASS + " LIMIT " + (limit - result.size()), null)) {
                while (cursor.moveToNext()) {
                    final Boolean closed = Translator.travels(cursor.getLong(1), policy.self()) ? policy.isProtected(cursor.getLong(1)) : Boolean.FALSE;
                    if (closed == null) {
                        continue; // it goes on waiting
                    }
                    final int flags = (closed ? Records.NO_FORWARDS : 0) | (cursor.getInt(3) != 0 ? Records.BURNED : 0) | (cursor.getInt(4) != 0 ? Records.DELETED : 0)
                        | (cursor.getInt(5) != 0 ? Records.VIEWED : 0) | (cursor.getInt(6) != 0 ? Records.KEPT_BY_ME : 0);
                    result.add(waiting("deleted", cursor.getLong(0), cursor.getLong(1), cursor.getInt(2), flags, cursor.getBlob(7), cursor.isNull(8) ? null : cursor.getString(8), policy));
                }
            }
        }
        if (result.size() < limit) {
            try (Cursor cursor = db().rawQuery("SELECT id, dialog_id, saved_at, data FROM edits WHERE passed = 0 AND " + MAY_PASS + " LIMIT " + (limit - result.size()), null)) {
                while (cursor.moveToNext()) {
                    result.add(waiting("edits", cursor.getLong(0), cursor.getLong(1), cursor.getInt(2), 0, cursor.getBlob(3), null, policy));
                }
            }
        }
        if (result.size() < limit) { // after the messages they belong to
            try (Cursor cursor = db().rawQuery("SELECT rowid, file FROM sync_files WHERE state = " + TO_TELL + " LIMIT " + (limit - result.size()), null)) {
                while (cursor.moveToNext()) {
                    final Waiting item = new Waiting();
                    try {
                        item.command = Command.record(Records.Body.decode(cursor.getBlob(1)));
                    } catch (Cbor.Malformed ignored) {
                        // nothing can be told of it
                    }
                    item.done = "UPDATE sync_files SET state = " + KNOWN + " WHERE rowid = " + cursor.getLong(0);
                    item.never = "DELETE FROM sync_files WHERE rowid = " + cursor.getLong(0);
                    result.add(item);
                }
            }
        }
        return result;
    }

    private static Waiting waiting(String table, long id, long dialogId, int savedAt, int flags, byte[] data, String words, Policy policy) {
        final Waiting item = new Waiting();
        final String update = "UPDATE " + table + " SET passed = %d WHERE rowid = " + id;
        item.done = String.format(java.util.Locale.US, update, PASSED);
        item.never = String.format(java.util.Locale.US, update, NEVER);
        if (Translator.travels(dialogId, policy.self())) {
            try {
                final TLRPC.Message message = message(dialogId, data);
                if (message != null && words != null) {
                    Translator.takeOff(message, words);
                }
                final Records.Body body = message == null ? null : "edits".equals(table) ? Translator.version(message, savedAt) : Translator.copy(message, savedAt, flags);
                if (words != null && body instanceof Records.Copy) {
                    ((Records.Copy) body).content.described = words;
                }
                item.command = body == null ? null : Command.record(body);
            } catch (Exception e) {
                item.command = null; // whatever is odd about this message, the others go on
            }
        }
        return item;
    }

    void passed(Waiting item, boolean accepted) {
        db().execSQL(accepted ? item.done : item.never);
    }

    boolean anyWaiting() {
        return number("SELECT EXISTS(SELECT 1 FROM sync_outbox) OR EXISTS(SELECT 1 FROM deleted WHERE passed = 0 AND " + MAY_PASS + ") OR EXISTS(SELECT 1 FROM edits WHERE passed = 0 AND " + MAY_PASS + ") OR EXISTS(SELECT 1 FROM sync_files WHERE state = " + TO_TELL + ")") != 0;
    }

    /** The user has deleted messages in Telegram: other devices do not keep them. */
    void postErasure(Records.Peer peer, Collection<Records.MsgId> ids) {
        for (List<Records.MsgId> part : parts(Records.sorted(ids), MESSAGES)) {
            post(Command.record(new Records.EraseMessages(peer, part, null)));
        }
    }

    private static <T> List<List<T>> parts(List<T> all, int size) {
        final List<List<T>> result = new ArrayList<>();
        for (int i = 0; i < all.size(); i += size) {
            result.add(all.subList(i, Math.min(all.size(), i + size)));
        }
        return result;
    }

    /**
     * Before the user erases these saved messages and versions here: other devices are told ({@code everywhere}), or it
     * is noted that they do not come back. {@code until}: with all that others have saved in these chats by then.
     */
    void erasing(String deletedWhere, String editsWhere, String[] args, boolean everywhere, Long until, long self) {
        if (!connected()) {
            return;
        }
        final HashMap<Records.Peer, ArrayList<Records.MsgId>> messages = new HashMap<>();
        final HashSet<Records.MsgKey> copies = new HashSet<>();
        if (deletedWhere != null) {
            forEach("deleted", deletedWhere, args, self, (id, message) -> {
                final Records.MsgKey key = Translator.key(message);
                if (everywhere) {
                    add(messages, key.peer, key.within());
                    copies.add(key);
                } else {
                    db().execSQL("INSERT OR REPLACE INTO sync_local(target) VALUES(?)", new Object[]{Cbor.encode(Records.Target.of(key))});
                }
            });
        }
        final HashMap<Records.Peer, ArrayList<Records.VersionKey>> versions = new HashMap<>();
        if (editsWhere != null) {
            forEach("edits", editsWhere, args, self, (id, message) -> {
                final Records.VersionKey key = Translator.versionKey(message);
                if (!everywhere) {
                    db().execSQL("INSERT OR REPLACE INTO sync_local(target) VALUES(?)", new Object[]{Cbor.encode(Records.Target.of(key))});
                } else if (!copies.contains(key.message)) { // those go with their message
                    add(versions, key.message.peer, key);
                }
            });
        }
        for (Map.Entry<Records.Peer, ArrayList<Records.MsgId>> entry : messages.entrySet()) {
            for (List<Records.MsgId> part : parts(Records.sorted(entry.getValue()), MESSAGES)) {
                post(Command.record(new Records.EraseMessages(entry.getKey(), part, until)));
            }
        }
        for (Map.Entry<Records.Peer, ArrayList<Records.VersionKey>> entry : versions.entrySet()) {
            for (List<Records.VersionKey> part : parts(Records.sorted(entry.getValue()), VERSIONS)) {
                post(Command.record(new Records.EraseVersions(entry.getKey(), part, until)));
            }
        }
    }

    /**
     * Before the user erases the media of these kinds on all devices, of one chat or (dialogId 0) of all; the messages stay.
     * A message that is named loses <b>all</b> its media, of each version and of the copy. So one that has media of another
     * kind too is not named: the kinds, which go with each record, reach the others of it.
     */
    void erasingMedia(long dialogId, boolean[] chosen, Long until, long self) {
        final ArrayList<Integer> kinds = new ArrayList<>();
        final StringBuilder here = new StringBuilder();
        for (int kind = TGHubHistoryStore.KIND_TEXT + 1; kind < TGHubHistoryStore.KIND_COUNT; kind++) {
            if (chosen[kind]) {
                kinds.addAll(kindsOf(kind));
                here.append(here.length() == 0 ? "" : ", ").append(kind);
            }
        }
        if (kinds.isEmpty() || !connected()) {
            return;
        }
        final String chat = dialogId != 0 ? "dialog_id = " + dialogId + " AND " : "", wanted = chat + "media_kind IN (" + here + ")";
        final HashMap<Records.Peer, ArrayList<Records.MsgId>> messages = new HashMap<>();
        final HashSet<Records.MsgKey> mixed = new HashSet<>();
        for (String table : new String[]{"deleted", "edits"}) {
            forEach(table, wanted, null, self, (id, message) -> {
                final Records.MsgKey key = Translator.key(message);
                add(messages, key.peer, key.within());
                if (isOther(message, kinds)) {
                    mixed.add(key);
                }
            });
            // Also what is hidden or cleared here: the others may show it
            try (Cursor cursor = db().rawQuery("SELECT dialog_id, data FROM " + table + " WHERE " + chat + "IFNULL(media_kind, 0) NOT IN (" + here + ") AND mid IN (SELECT mid FROM deleted WHERE "
                + wanted + " UNION SELECT mid FROM edits WHERE " + wanted + ")", null)) {
                while (cursor.moveToNext()) {
                    final TLRPC.Message message = message(cursor.getLong(0), cursor.getBlob(1));
                    if (message != null && isOther(message, kinds)) {
                        mixed.add(Translator.key(message));
                    }
                }
            }
        }
        for (Map.Entry<Records.Peer, ArrayList<Records.MsgId>> entry : messages.entrySet()) {
            final ArrayList<Records.MsgId> named = new ArrayList<>();
            for (Records.MsgId id : Records.sorted(entry.getValue())) {
                if (!mixed.contains(new Records.MsgKey(entry.getKey(), id.date, id.id))) {
                    named.add(id);
                }
            }
            if (named.isEmpty()) {
                post(Command.record(new Records.EraseMedia(entry.getKey(), named, kinds, until)));
            }
            for (List<Records.MsgId> part : parts(named, MESSAGES)) {
                post(Command.record(new Records.EraseMedia(entry.getKey(), part, kinds, until)));
            }
        }
    }

    private static boolean isOther(TLRPC.Message message, List<Integer> kinds) {
        final Records.Media media = Translator.media(message);
        return media != null && !kinds.contains(media.kind);
    }

    private static <T> void add(HashMap<Records.Peer, ArrayList<T>> map, Records.Peer peer, T item) {
        ArrayList<T> list = map.get(peer);
        if (list == null) {
            map.put(peer, list = new ArrayList<>());
        }
        list.add(item);
    }

    private interface Each {
        void row(long id, TLRPC.Message message);
    }

    private void forEach(String table, String where, String[] args, long self, Each each) {
        try (Cursor cursor = db().rawQuery("SELECT rowid, dialog_id, data FROM " + table + " WHERE hidden = 0 AND (" + where + ")", args)) {
            while (cursor.moveToNext()) {
                final long dialogId = cursor.getLong(1);
                final TLRPC.Message message = Translator.travels(dialogId, self) ? message(dialogId, cursor.getBlob(2)) : null;
                if (message != null && Translator.key(message) != null) {
                    each.row(cursor.getLong(0), message);
                }
            }
        }
    }

    // --- what other devices have done ---

    /** Applies an event about saved messages; false: it is about something else. Twice does no harm. */
    boolean apply(Output.Event event, Policy policy) {
        switch (event.kind) {
            case Output.Event.MERGED:
                return merged(event.body, policy);
            case Output.Event.ERASED:
            case Output.Event.RETURNED:
                hide(event.body, event.kind == Output.Event.ERASED);
                return true;
            case Output.Event.HIDDEN:
                forRow("deleted", event.message, (id, message) -> {
                    db().execSQL("UPDATE deleted SET hidden = " + CLEARED + " WHERE hidden <= 0 AND rowid = " + id);
                    changed(message.dialog_id).add(message.id);
                });
                return true;
            case Output.Event.GONE:
                if (event.reason == Output.Event.LOST_MESSAGE) {
                    gone(event.target, event.about, policy.now());
                    return true;
                }
                if (event.reason == Output.Event.LOST_FILE) {
                    goneFile(event.target, event.about);
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private boolean merged(Records.Body body, Policy policy) {
        if (body instanceof Records.Copy) {
            copy((Records.Copy) body, policy);
        } else if (body instanceof Records.Version) {
            final Records.Version version = (Records.Version) body;
            version(version, policy);
            // One that was only the other text of the message is a version of its own right now
            forVersion(version.key(), (row, message) -> db().execSQL("UPDATE edits SET passed = " + PASSED + " WHERE " + OTHER_TEXT + " AND rowid = " + row));
        } else if (body instanceof Records.EraseMessages || body instanceof Records.EraseVersions || body instanceof Records.EraseMedia) {
            if (state("leaving") != null && state(DELETE_ERASED) == null) {
                hide(body, true); // this device is on its way out, and the user keeps what others have erased
                return true;
            }
            erase(body);
        } else if (body instanceof Records.StoredFile) {
            stored((Records.StoredFile) body);
        } else if (body instanceof Records.Evict) {
            for (byte[] blob : ((Records.Evict) body).blobs) {
                db().execSQL("DELETE FROM sync_files WHERE blob = ?", new Object[]{blob});
            }
        } else {
            return body instanceof Records.OwnClear; // which copies are not shown any more comes as Hidden
        }
        return true;
    }

    /** For good. */
    private void erase(Records.Body body) {
        if (body instanceof Records.EraseMessages) {
            final Records.EraseMessages erase = (Records.EraseMessages) body;
            for (Records.MsgId id : erase.ids) {
                final Records.MsgKey key = new Records.MsgKey(erase.peer, id.date, id.id);
                forRow("deleted", key, (row, message) -> remove("deleted", "rowid = " + row, null, true));
                forRow("edits", key, (row, message) -> remove("edits", "rowid = " + row, null, true));
            }
        } else if (body instanceof Records.EraseVersions) {
            for (Records.VersionKey key : ((Records.EraseVersions) body).keys) {
                forVersion(key, (row, message) -> remove("edits", "rowid = " + row, null, true));
            }
        } else {
            forMedia((Records.EraseMedia) body, (table, row) -> removeMedia(table, "rowid = " + row, null));
        }
    }

    private void copy(Records.Copy copy, Policy policy) {
        final long dialogId = Translator.dialogId(copy.key.peer);
        if (!Translator.travels(dialogId, policy.self())) {
            return;
        }
        final int deleted = copy.flags & Records.DELETED, burned = copy.flags & Records.BURNED, viewed = copy.flags & Records.VIEWED;
        final String words = Translator.words(copy); // each device's own: no text of the message's
        final Object[] facts = {deleted != 0 ? 1 : 0, burned != 0 ? 1 : 0, viewed != 0 ? 1 : 0, dialogId, copy.key.id};
        byte[] data = null, by = null;
        String oldWords = null;
        boolean received = false, waits = false, exists = false;
        int savedAt = 0;
        long goneAt = 0;
        try (Cursor cursor = db().rawQuery("SELECT data, received, passed, saved_at, gone_at, gone_by, words FROM deleted WHERE dialog_id = " + dialogId + " AND mid = " + copy.key.id, null)) {
            if (cursor.moveToNext()) {
                exists = true;
                data = cursor.getBlob(0);
                received = cursor.getInt(1) != 0;
                waits = cursor.getInt(2) == TO_PASS;
                savedAt = cursor.getInt(3);
                goneAt = cursor.getLong(4);
                by = cursor.isNull(5) ? null : cursor.getBlob(5);
                oldWords = cursor.isNull(6) ? null : cursor.getString(6);
            }
        }
        if (!exists) {
            // A channel this device has not met looks like a group to it
            final int chatType = (copy.flags & Records.POST) != 0 ? TGHubHistorySettings.CHAT_CHANNEL : policy.chatType(dialogId);
            if (!policy.keepsDeleted(dialogId) || expired(copy.captured, chatType, policy) || erasedHere(Records.Target.of(copy.key))) {
                return;
            }
            final TLRPC.Message message = Translator.message(copy, policy.self(), policy.ids());
            final ContentValues values = values(dialogId, message, chatType, copy.captured, copy.content.media);
            values.put("topic_id", copy.content.topic == null ? 0 : copy.content.topic);
            values.put("date", message.date);
            values.put("is_deleted", (Integer) facts[0]);
            values.put("burned", (Integer) facts[1]);
            values.put("viewed", viewed != 0 ? 2 : 0); // there, not here
            values.put("words", words);
            values.put("kept", (copy.flags & Records.KEPT_BY_ME) != 0 ? 1 : 0);
            if (deleted != 0 && (copy.flags & Records.KEPT_BY_ME) == 0 && !message.out && savedSince(copy.captured)) {
                values.put("unseen", 1); // unless the user has seen it: TGHubUnseen looks, once this is saved
                values.put("unseen_topic", copy.content.topic == null ? 0 : copy.content.topic);
            }
            db().insertOrThrow("deleted", null, values);
            reconsider(Records.Target.of(copy.key));
            changed(dialogId);
            return;
        }
        final TLRPC.Message old = message(dialogId, data);
        if (old == null || old.date != copy.key.date) {
            return; // another message, whatever it is
        }
        known("deleted", "dialog_id = " + dialogId + " AND mid = " + copy.key.id);
        captured("deleted", "dialog_id = " + dialogId + " AND mid = " + copy.key.id, copy.captured);
        // The state joined from all devices, in place of ours; but what this device has not told yet still counts.
        db().execSQL(waits ? "UPDATE deleted SET is_deleted = is_deleted | ?, burned = burned | ?, viewed = CASE WHEN viewed <> 0 THEN viewed ELSE 2 * ? END WHERE dialog_id = ? AND mid = ?"
            : "UPDATE deleted SET is_deleted = ?, burned = ?, viewed = ? * CASE viewed WHEN 1 THEN 1 ELSE 2 END WHERE dialog_id = ? AND mid = ?", facts);
        final TLRPC.Message message = Translator.message(copy, policy.self(), policy.ids());
        // No record ever takes a protection off
        final boolean closed = old.noforwards || (copy.flags & Records.NO_FORWARDS) != 0;
        final boolean once = old.media != null && old.media.ttl_seconds != 0 || (copy.flags & Records.SELF_DESTRUCT) != 0;
        if (Translator.protect(old, closed, once)) {
            replace(dialogId, old, oldWords);
        }
        final String text = copy.content.text.text;
        final String said = Translator.plain(old.message, oldWords);
        final boolean other = !said.isEmpty() && !text.equals(said);
        if (other && (!received || text.isEmpty())) {
            otherText(copy, policy);
            changed(dialogId);
            return;
        }
        if (other) { // theirs was another device's as well: the one all agree on takes its place
            Translator.takeOff(old, oldWords);
            earlierText(copy.key, old, savedAt, goneAt, by, policy);
        }
        forRow("edits", copy.key, (row, edit) -> { // the text of the message itself does not stand beside it
            if (text.equals(edit.message)) {
                db().execSQL("DELETE FROM edits WHERE " + OTHER_TEXT + " AND rowid = " + row);
            }
        });
        if (!received) {
            hideOtherTexts(copy.key, java.util.Collections.emptyList(), policy.now()); // all devices agree with ours again
        }
        if (received) {
            keepMedia(message, old);
        } else if (words != null || text.equals(said) && message.entities.size() <= old.entities.size()) {
            changed(dialogId);
            return; // ours says no less, and knows more of what no record carries
        } else {
            old.message = message.message;
            old.entities = message.entities;
            Translator.prepend(old, oldWords);
            old.flags = message.entities.isEmpty() ? old.flags & ~128 : old.flags | 128;
        }
        Translator.protect(message, closed, once);
        replace(dialogId, received ? message : old, received ? words : oldWords);
        changed(dialogId);
    }

    private void replace(long dialogId, TLRPC.Message message, String words) {
        db().execSQL("UPDATE deleted SET data = ?, text = ?, words = ? WHERE dialog_id = ? AND mid = ?",
            new Object[]{TGHubHistoryStore.serialize(message), message.message, words, dialogId, message.id});
    }

    /** Of a version that is only the other text of a saved message. */
    private static final String OTHER_TEXT = "received = 1 AND passed = " + NEVER;

    /**
     * The devices have a different text for a message this device has saved itself: ours stays, and theirs stands beside it,
     * among the versions of the message. Which of them is right, only the user can tell.
     */
    private void otherText(Records.Copy copy, Policy policy) {
        if (copy.content.text.text.isEmpty()) {
            return; // it says less, not something else
        }
        final long date = copy.content.edited == null ? copy.key.date : copy.content.edited;
        final Records.Version version = new Records.Version(copy.key, (int) Math.min(date, Integer.MAX_VALUE), copy.captured, copy.content.text, null);
        if (version(version, policy)) {
            forVersion(version.key(), (row, message) -> db().execSQL("UPDATE edits SET passed = " + NEVER + " WHERE rowid = " + row));
        }
    }

    /** The text of another device that is not the message's any more. If it was hidden until the user decides, it stays so. */
    private void earlierText(Records.MsgKey key, TLRPC.Message old, int savedAt, long goneAt, byte[] by, Policy policy) {
        final Records.Version whole = Translator.version(old, savedAt);
        final Records.Version version = new Records.Version(key, whole.date, savedAt, whole.text, null);
        final boolean fresh = version(version, policy);
        forVersion(version.key(), (row, message) -> {
            if (fresh) {
                db().execSQL("UPDATE edits SET passed = " + NEVER + " WHERE rowid = " + row);
            }
            if (goneAt > 0) {
                db().execSQL("UPDATE edits SET hidden = " + GONE + ", gone_at = " + goneAt + ", gone_by = ? WHERE " + OTHER_TEXT + " AND rowid = " + row, new Object[]{by});
            }
        });
    }

    private void hideOtherTexts(Records.MsgKey key, List<byte[]> by, int now) {
        forRow("edits", key, (row, message) -> db().execSQL("UPDATE edits SET hidden = " + GONE + ", gone_at = " + now + ", gone_by = " + joined(by) + " WHERE hidden = 0 AND " + OTHER_TEXT + " AND rowid = " + row));
    }

    private static String joined(List<byte[]> ids) {
        final StringBuilder all = new StringBuilder();
        for (byte[] id : ids) {
            all.append(hex(id));
        }
        return ids.isEmpty() ? "NULL" : "x'" + all + "'";
    }

    /** Returns whether it is new here. */
    private boolean version(Records.Version version, Policy policy) {
        final long dialogId = Translator.dialogId(version.message.peer);
        if (!Translator.travels(dialogId, policy.self())) {
            return false;
        }
        final boolean[] here = {false};
        forVersion(version.key(), (row, message) -> {
            here[0] = true; // the key holds the text, so there is nothing newer in it
            known("edits", "rowid = " + row);
            captured("edits", "rowid = " + row, version.captured);
        });
        final int chatType = policy.chatType(dialogId);
        if (here[0] || !policy.keepsEdits(dialogId) || expired(version.captured, chatType, policy)
            || erasedHere(Records.Target.of(version.key())) || erasedHere(Records.Target.of(version.message))) {
            return false;
        }
        final TLRPC.Message message = Translator.message(version, false, policy.ids());
        db().insertOrThrow("edits", null, values(dialogId, message, chatType, version.captured, version.media));
        reconsider(Records.Target.of(version.key()));
        changed(dialogId);
        return true;
    }

    /** The message has come after its file. */
    private void reconsider(Records.Target target) {
        db().execSQL("UPDATE sync_files SET state = " + KNOWN + " WHERE state = " + ON_DEMAND + " AND target = ?", new Object[]{Cbor.encode(target)});
    }

    /** After a change of the switches. */
    void reconsiderFiles() {
        db().execSQL("UPDATE sync_files SET state = " + KNOWN + " WHERE state = " + ON_DEMAND);
    }

    private static ContentValues values(long dialogId, TLRPC.Message message, int chatType, int captured, Records.Media media) {
        final ContentValues values = new ContentValues();
        values.put("dialog_id", dialogId);
        values.put("mid", message.id);
        values.put("chat_type", chatType);
        values.put("saved_at", captured);
        values.put("media_cleared", 0);
        values.put("data", TGHubHistoryStore.serialize(message));
        values.put("media_kind", media == null ? TGHubHistoryStore.KIND_TEXT : kindOf(media.kind));
        values.put("media_size", 0); // nothing on this device yet
        values.put("text", message.message);
        values.put("received", 1);
        values.put("passed", PASSED);
        return values;
    }

    /** The file that is here already belongs to the ids of the medium as it was. */
    private static void keepMedia(TLRPC.Message message, TLRPC.Message old) {
        if (old.media != null && message.media != null && old.media.getClass() == message.media.getClass() && !(old.media instanceof TLRPC.TL_messageMediaEmpty)) {
            message.media = old.media;
        }
    }

    private boolean expired(int captured, int chatType, Policy policy) {
        final int days = policy.retentionDays(chatType);
        return days > 0 && captured < policy.now() - days * 86400L && !agePaused();
    }

    private boolean erasedHere(Records.Target target) {
        return number("SELECT COUNT(*) FROM sync_local WHERE target = x'" + hex(Cbor.encode(target)) + "'") != 0;
    }

    /** Erased by another device, for a week still to be taken back; or taken back. */
    private void hide(Records.Body body, boolean hidden) {
        // The last word counts: what was erased does not wait for the user any more
        final String set = hidden ? "hidden = CASE hidden WHEN " + CLEARED + " THEN hidden ELSE " + ERASED + " END, gone_at = 0, gone_by = NULL WHERE 1" : "hidden = 0, " + AGAIN + " WHERE hidden IN(" + ERASED + ", -" + ERASED + ")";
        if (body instanceof Records.EraseMessages) {
            final Records.EraseMessages erase = (Records.EraseMessages) body;
            for (Records.MsgId id : erase.ids) {
                final Records.MsgKey key = new Records.MsgKey(erase.peer, id.date, id.id);
                for (String table : new String[]{"deleted", "edits"}) {
                    forRow(table, key, (row, message) -> {
                        db().execSQL("UPDATE " + table + " SET " + set + " AND rowid = " + row);
                        final HashSet<Integer> gone = changed(message.dialog_id);
                        if (hidden && "deleted".equals(table)) {
                            gone.add(message.id);
                        }
                    });
                }
            }
        } else if (body instanceof Records.EraseVersions) {
            for (Records.VersionKey key : ((Records.EraseVersions) body).keys) {
                forVersion(key, (row, message) -> {
                    db().execSQL("UPDATE edits SET " + set + " AND rowid = " + row);
                    changed(message.dialog_id);
                });
            }
        } else if (body instanceof Records.EraseMedia) {
            forMedia((Records.EraseMedia) body, (table, row) -> db().execSQL("UPDATE " + table + " SET media_hidden = "
                + (hidden ? String.valueOf(ERASED) : "0, " + AGAIN) + " WHERE rowid = " + row + (hidden ? "" : " AND media_hidden IN(" + ERASED + ", -" + ERASED + ")")));
        }
    }

    /** Of a row that is saved or told once more: the first time counts. */
    static final String FIRST_SAVED = "CASE WHEN captured IS NULL AND passed = " + PASSED + " THEN saved_at ELSE captured END";

    /** When all devices together have saved it first. What this one has not told yet still counts. */
    private void captured(String table, String where, int captured) {
        db().execSQL("UPDATE " + table + " SET captured = CASE WHEN passed = " + TO_PASS + " THEN MIN(saved_at, ?1) ELSE ?1 END WHERE " + where, new Object[]{captured});
    }

    /** What this device has saved itself is passed once more. */
    private static final String AGAIN = "passed = CASE WHEN received = 0 THEN 0 ELSE passed END, upload = CASE WHEN received = 0 AND media_path IS NOT NULL THEN -1 ELSE upload END";

    /** The other devices have it, or have it again. */
    private void known(String table, String where) {
        db().execSQL("UPDATE " + table + " SET hidden = CASE hidden WHEN " + GONE + " THEN 0 ELSE hidden END, gone_at = 0, gone_by = NULL WHERE gone_at > 0 AND " + where);
    }

    /**
     * The other devices know nothing of it any more: ours is told again; theirs is not shown, but kept until the user
     * decides, for it may be a stolen device that has brought this about. Its file is fetched as long as the server has it.
     */
    private void gone(Records.Target target, List<byte[]> by, int now) {
        final String table = target.copy != null ? "deleted" : "edits";
        final Each each = (row, message) -> {
            if (number("SELECT received FROM " + table + " WHERE rowid = " + row) != 0) {
                db().execSQL("UPDATE " + table + " SET hidden = CASE hidden WHEN " + CLEARED + " THEN hidden ELSE " + GONE + " END, gone_at = " + now + ", gone_by = " + joined(by) + ", captured = NULL WHERE gone_at = 0 AND rowid = " + row);
                fetchSoon(target);
                final HashSet<Integer> shown = changed(message.dialog_id);
                if ("deleted".equals(table)) {
                    shown.add(message.id);
                }
            } else {
                db().execSQL("UPDATE " + table + " SET hidden = 0, gone_at = 0, gone_by = NULL, captured = NULL, " + AGAIN + " WHERE rowid = " + row);
                if (number("SELECT media_path IS NOT NULL FROM " + table + " WHERE rowid = " + row) != 0) {
                    forgetFile(target); // of a file that is another device's only the user may say more
                }
                changed(message.dialog_id);
            }
        };
        if (target.copy != null) {
            forRow(table, target.copy, each);
            hideOtherTexts(target.copy, by, now);
        } else {
            forVersion(target.version, each);
        }
    }

    /** The same for a file alone. */
    private void goneFile(Records.Target target, List<byte[]> by) {
        final boolean[] kept = {false};
        forTarget(target, (table, row) -> {
            if (number("SELECT gone_at FROM " + table + " WHERE rowid = " + row) != 0) {
                kept[0] = true; // it goes with its message, and may come back with it
            } else if (number("SELECT media_path IS NOT NULL AND fetched = 0 FROM " + table + " WHERE rowid = " + row) != 0) {
                db().execSQL("UPDATE " + table + " SET upload = -1 WHERE rowid = " + row); // ours
            } else if (number("SELECT media_cleared FROM " + table + " WHERE rowid = " + row) == 0) {
                kept[0] = true;
                db().execSQL("UPDATE " + table + " SET media_hidden = " + GONE + ", gone_by = " + joined(by) + " WHERE rowid = " + row);
                changed(Translator.dialogId(target.message().peer));
            }
        });
        if (kept[0]) {
            fetchSoon(target);
        } else {
            forgetFile(target);
        }
    }

    private void fetchSoon(Records.Target target) {
        db().execSQL("UPDATE sync_files SET state = " + KNOWN + " WHERE state <> " + LOADING + " AND target = ?", new Object[]{Cbor.encode(target)});
    }

    // --- finding rows ---

    private interface EachRow {
        void row(String table, long id);
    }

    /** The rows of this message: its copy, or all its versions. Its date must be the same, or it is another one. */
    private void forRow(String table, Records.MsgKey key, Each each) {
        final long dialogId = Translator.dialogId(key.peer);
        final ArrayList<Long> ids = new ArrayList<>();
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT rowid, data FROM " + table + " WHERE dialog_id = " + dialogId + " AND mid = " + key.id, null)) {
            while (cursor.moveToNext()) {
                final TLRPC.Message message = message(dialogId, cursor.getBlob(1));
                if (message != null && message.date == key.date) {
                    ids.add(cursor.getLong(0));
                    messages.add(message);
                }
            }
        }
        for (int i = 0; i < ids.size(); i++) {
            each.row(ids.get(i), messages.get(i));
        }
    }

    private void forVersion(Records.VersionKey key, Each each) {
        forRow("edits", key.message, (row, message) -> {
            if (key.equals(Translator.versionKey(message))) {
                each.row(row, message);
            }
        });
    }

    private void forTarget(Records.Target target, EachRow each) {
        if (target.copy != null) {
            forRow("deleted", target.copy, (row, message) -> each.row("deleted", row));
        } else {
            forVersion(target.version, (row, message) -> each.row("edits", row));
        }
    }

    /**
     * The media of the messages it names: of each version and of the copy, if that had been saved by {@code until}; without it
     * all. What comes later than an erasure keeps its media. The kinds say nothing about these messages.
     */
    private void forMedia(Records.EraseMedia erase, EachRow each) {
        for (Records.MsgId id : erase.ids) {
            for (String table : new String[]{"deleted", "edits"}) {
                forRow(table, new Records.MsgKey(erase.peer, id.date, id.id), (row, message) -> {
                    if (Translator.media(message) != null && (erase.until == null || number("SELECT IFNULL(captured, saved_at) FROM " + table + " WHERE rowid = " + row) <= erase.until)) {
                        each.row(table, row);
                        changed(message.dialog_id);
                    }
                });
            }
        }
    }

    // --- removing ---

    private void dropFiles(String table, String where, String[] args) {
        try (Cursor cursor = db().rawQuery("SELECT media_path FROM " + table + " WHERE media_path IS NOT NULL AND " + where, args)) {
            while (cursor.moveToNext()) {
                files.add(cursor.getString(0));
            }
        }
    }

    private void remove(String table, String where, String[] args, boolean tell) {
        dropFiles(table, where, args);
        if (tell) {
            try (Cursor cursor = db().rawQuery("SELECT dialog_id, mid FROM " + table + " WHERE " + where, args)) {
                while (cursor.moveToNext()) {
                    final HashSet<Integer> gone = changed(cursor.getLong(0));
                    if ("deleted".equals(table)) {
                        gone.add(cursor.getInt(1));
                    }
                }
            }
        }
        db().delete(table, where, args);
    }

    private void removeMedia(String table, String where, String[] args) {
        dropFiles(table, where, args);
        db().execSQL("UPDATE " + table + " SET media_cleared = 1, media_hidden = 0, media_path = NULL, media_size = 0, upload = 2 WHERE " + where);
    }

    // --- files ---

    static final class Medium {
        String table;
        long row;
        long dialogId;
        int kind;
        /** Of the file of this device, if there is one. */
        String path;
        boolean cleared;
        /** Hidden until the user decides, with its message or alone. */
        boolean gone;
        /** To be uploaded though the server should have it. */
        boolean again;
        /** {@link #WHOLE}. */
        boolean whole;
        Records.Target target;
    }

    private Medium medium(String table, long row) {
        try (Cursor cursor = db().rawQuery("SELECT dialog_id, media_kind, media_path, media_cleared OR media_hidden OR hidden, data, media_cleared = 0 AND (" + ANY_GONE + "), upload FROM " + table + " WHERE rowid = " + row, null)) {
            if (!cursor.moveToNext()) {
                return null;
            }
            final Medium medium = new Medium();
            medium.table = table;
            medium.row = row;
            medium.dialogId = cursor.getLong(0);
            medium.kind = cursor.getInt(1);
            medium.path = cursor.isNull(2) ? null : cursor.getString(2);
            medium.cleared = cursor.getInt(3) != 0;
            medium.gone = cursor.getInt(5) != 0;
            medium.again = cursor.getInt(6) == -2;
            medium.whole = cursor.getInt(6) == WHOLE;
            final TLRPC.Message message = message(medium.dialogId, cursor.getBlob(4));
            medium.target = message == null ? null : target(table, message);
            return medium.target == null ? null : medium;
        }
    }

    Medium medium(Records.Target target) {
        final Medium[] result = {null};
        forTarget(target, (table, row) -> result[0] = medium(table, row));
        return result[0];
    }

    private static Records.Target target(String table, TLRPC.Message message) {
        if (Translator.key(message) == null) {
            return null;
        }
        return "deleted".equals(table) ? Records.Target.of(Translator.key(message)) : Records.Target.of(Translator.versionKey(message));
    }

    private static final String TO_UPLOAD = "upload < 2 AND upload <= 0 AND media_path IS NOT NULL AND passed = 1 AND hidden = 0 AND media_hidden = 0 AND media_cleared = 0";

    /** The next files of this device to be uploaded; those that never are get marked. */
    ArrayList<Medium> toUpload(int most, long self) {
        final ArrayList<Medium> result = new ArrayList<>();
        for (String table : new String[]{"deleted", "edits"}) {
            final ArrayList<Long> rows = new ArrayList<>();
            try (Cursor cursor = db().rawQuery("SELECT rowid FROM " + table + " WHERE " + TO_UPLOAD + " LIMIT 50", null)) {
                while (cursor.moveToNext()) {
                    rows.add(cursor.getLong(0));
                }
            }
            for (long row : rows) {
                if (result.size() >= most) {
                    return result;
                }
                final Medium medium = medium(table, row);
                if (medium == null || medium.kind == TGHubHistoryStore.KIND_TEXT || !Translator.travels(medium.dialogId, self) || (medium.whole ? isThere(medium, new File(medium.path).length()) : file(medium.target) != null && number("SELECT upload FROM " + table + " WHERE rowid = " + row) == 0)) {
                    uploaded(table, row, NEVER);
                } else {
                    result.add(medium);
                }
            }
        }
        return result;
    }

    /** Files of this device that are not on the server yet, though they are to be; and files that are to come by themselves. */
    int filesToUpload() {
        long count = 0;
        for (String table : new String[]{"deleted", "edits"}) {
            count += number("SELECT COUNT(*) FROM " + table + " WHERE " + TO_UPLOAD + " OR upload = 1 AND fetched = 0 AND media_path IS NOT NULL");
        }
        return (int) count;
    }

    int filesToDownload() {
        return (int) number("SELECT COUNT(*) FROM sync_files WHERE state IN (" + KNOWN + ", " + LOADING + ")");
    }

    /** Whether the server has a file at least as large as this device's one of {@code size} bytes. */
    boolean isThere(Medium medium, long size) {
        final Records.StoredFile known = file(medium.target);
        return known != null && known.size >= size;
    }

    void uploaded(String table, long row, int state) {
        db().execSQL("UPDATE " + table + " SET upload = " + state + " WHERE rowid = " + row);
    }

    void uploaded(Records.Target target, int state) {
        forTarget(target, (table, row) -> uploaded(table, row, state));
    }

    /** Whether the engine had this upload, and not a download. */
    boolean uploading(Records.Target target) {
        final boolean[] result = {false};
        forTarget(target, (table, row) -> result[0] |= number("SELECT upload = 1 AND fetched = 0 AND media_path IS NOT NULL FROM " + table + " WHERE rowid = " + row) != 0);
        return result[0];
    }

    void stored(Records.StoredFile file) {
        final byte[] target = Cbor.encode(file.target);
        final byte[] known = blob("SELECT blob FROM sync_files WHERE target = x'" + hex(target) + "'");
        if (known == null || !java.util.Arrays.equals(known, file.blob)) {
            db().execSQL("INSERT OR REPLACE INTO sync_files(target, blob, file, state) VALUES(?, ?, ?, " + KNOWN + ")", new Object[]{target, file.blob, Cbor.encode(file)});
        }
        forTarget(file.target, (table, row) -> {
            db().execSQL("UPDATE " + table + " SET upload = CASE WHEN upload = " + WHOLE + " AND media_path IS NOT NULL AND media_size > " + file.size + " THEN upload ELSE 2 END, media_hidden = CASE media_hidden WHEN " + GONE + " THEN 0 ELSE media_hidden END, gone_by = CASE WHEN gone_at > 0 THEN gone_by END WHERE rowid = " + row);
            changed(Translator.dialogId(file.target.message().peer));
        });
    }

    Records.StoredFile file(Records.Target target) {
        return stored("target", Cbor.encode(target));
    }

    Records.StoredFile fileOf(byte[] blob) {
        return stored("blob", blob);
    }

    private Records.StoredFile stored(String column, byte[] value) {
        final byte[] file = blob("SELECT file FROM sync_files WHERE " + column + " = x'" + hex(value) + "'");
        try {
            return file == null ? null : (Records.StoredFile) Records.Body.decode(file);
        } catch (Cbor.Malformed e) {
            return null;
        }
    }

    /** -1: the server does not have it. */
    int fileState(Records.Target target) {
        return (int) number("SELECT IFNULL((SELECT state FROM sync_files WHERE target = x'" + hex(Cbor.encode(target)) + "'), -1)");
    }

    void setFileState(Records.Target target, int state) {
        db().execSQL("UPDATE sync_files SET state = " + state + " WHERE target = ?", new Object[]{Cbor.encode(target)});
    }

    /** What is on the server and has come after all that is being fetched, the newest first. */
    ArrayList<Records.StoredFile> notFetched(int limit) {
        return files("state = " + KNOWN + " AND rowid > (SELECT IFNULL(MAX(rowid), -1) FROM sync_files WHERE state = " + LOADING + ")", 0, limit);
    }

    /** What the engine was asked for, the newest first. */
    ArrayList<Records.StoredFile> loading() {
        return files("state = " + LOADING, 0, Integer.MAX_VALUE);
    }

    /** What is not here yet of a chat, also what is being fetched, the newest first. */
    ArrayList<Records.StoredFile> filesOf(long dialogId, int limit) {
        return files("state IN (" + KNOWN + ", " + LOADING + ")", dialogId, limit);
    }

    /** So many of the newest are looked at for those of one chat. */
    private static final int LOOKED_AT = 2000;

    private ArrayList<Records.StoredFile> files(String where, long dialogId, int limit) {
        final ArrayList<Records.StoredFile> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT file FROM sync_files WHERE " + where + " ORDER BY rowid DESC LIMIT " + (dialogId == 0 ? limit : LOOKED_AT), null)) {
            while (result.size() < limit && cursor.moveToNext()) {
                try {
                    final Records.StoredFile file = (Records.StoredFile) Records.Body.decode(cursor.getBlob(0));
                    if (dialogId == 0 || Translator.dialogId(file.target.message().peer) == dialogId) {
                        result.add(file);
                    }
                } catch (Cbor.Malformed ignored) {
                }
            }
        }
        return result;
    }

    File temporary(byte[] blob) {
        return new File(history.mediaDir(), "sync_" + hex(blob) + ".part");
    }

    /** Another device has passed on only a part of this photo; what it passes on later may be the whole. */
    boolean replaceable(Medium medium) {
        return medium.kind == TGHubHistoryStore.KIND_PHOTO && medium.path != null
            && number("SELECT received AND fetched FROM " + medium.table + " WHERE rowid = " + medium.row) != 0 && TGHubPartialPhoto.is(new File(medium.path));
    }

    /**
     * The whole file is here and checked: it becomes the message's own. False: the message is not here any more, or another
     * file has taken the place of this one; what came of it after that was not kept.
     */
    boolean fetched(Records.StoredFile file) {
        final File from = temporary(file.blob);
        final Records.StoredFile known = file(file.target);
        if (known != null && !java.util.Arrays.equals(known.blob, file.blob)) {
            from.delete();
            return false;
        }
        final Medium medium = medium(file.target);
        final Records.MsgKey key = file.target.message();
        final File to = new File(history.mediaDir(), Translator.dialogId(key.peer) + "_" + key.id + "_s_" + hex(file.blob));
        final boolean better = medium != null && replaceable(medium);
        final boolean wanted = medium != null && (medium.path == null || better) && (medium.gone || !medium.cleared);
        if (wanted) {
            if (to.exists() || from.length() == file.size && from.renameTo(to)) {
                from.delete(); // still there if a version of this message has brought the same file
                if (better && !medium.path.equals(to.getAbsolutePath())) {
                    files.add(medium.path);
                }
                db().execSQL("UPDATE " + medium.table + " SET media_path = ?, media_size = ?, fetched = 1, upload = 2 WHERE rowid = " + medium.row, new Object[]{to.getAbsolutePath(), to.length()});
                setFileState(file.target, LOADED);
                changed(medium.dialogId);
                return true;
            }
        }
        from.delete();
        setFileState(file.target, wanted ? FAILED : LOADED);
        return false;
    }

    /** How many messages and files this device holds, for the daily report. */
    ArrayList<Command.Held> held() {
        final TreeMap<Integer, long[]> all = new TreeMap<>();
        for (String table : new String[]{"deleted", "edits"}) {
            try (Cursor cursor = db().rawQuery("SELECT media_kind, COUNT(*), SUM(LENGTH(data)), SUM(media_path IS NOT NULL), SUM(CASE WHEN media_path IS NOT NULL THEN media_size ELSE 0 END) FROM " + table + " WHERE passed < 2 GROUP BY media_kind", null)) {
                while (cursor.moveToNext()) {
                    count(all, -1, cursor.getLong(1), cursor.getLong(2));
                    final ArrayList<Integer> kinds = kindsOf(cursor.getInt(0));
                    if (!kinds.isEmpty()) {
                        count(all, kinds.get(0), cursor.getLong(3), cursor.getLong(4));
                    }
                }
            }
        }
        final ArrayList<Command.Held> result = new ArrayList<>();
        for (Map.Entry<Integer, long[]> entry : all.entrySet()) {
            result.add(new Command.Held(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
        }
        return result;
    }

    private static void count(TreeMap<Integer, long[]> all, int kind, long count, long bytes) {
        final long[] sum = all.containsKey(kind) ? all.get(kind) : new long[2];
        sum[0] += count;
        sum[1] += bytes;
        all.put(kind, sum);
    }

    // --- seen marks ---

    /** The mark all devices know of a chat or topic, 0 if none. */
    int seen(String mark) {
        try (Cursor cursor = db().rawQuery("SELECT id FROM sync_seen WHERE mark = ?", new String[]{mark})) {
            return cursor.moveToNext() ? cursor.getInt(0) : 0;
        }
    }

    void setSeen(String mark, int id) {
        db().execSQL("INSERT OR REPLACE INTO sync_seen(mark, id) VALUES(?, ?)", new Object[]{mark, id});
    }

    private static final String DUE = "due_";

    /** Such a mark has come from the others; {@code known} was the one before. It waits until it is among this device's marks. */
    void seenCame(String mark, int known, int id) {
        setSeen(mark, id);
        setState(DUE + mark, String.valueOf(known).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    /** Those that wait, each with the one known before it. */
    HashMap<String, Integer> seenDue() {
        final HashMap<String, Integer> result = new HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT name, value FROM sync_state WHERE substr(name, 1, " + DUE.length() + ") = '" + DUE + "'", null)) {
            while (cursor.moveToNext()) {
                result.put(cursor.getString(0).substring(DUE.length()), Integer.parseInt(new String(cursor.getBlob(1), java.nio.charset.StandardCharsets.US_ASCII)));
            }
        }
        return result;
    }

    /** These have been taken over, and are saved; a newer one goes on waiting. */
    void seenTaken(Map<String, Integer> marks) {
        db().beginTransaction();
        try {
            for (Map.Entry<String, Integer> entry : marks.entrySet()) {
                if (seen(entry.getKey()) == entry.getValue()) {
                    setState(DUE + entry.getKey(), null);
                }
            }
            db().setTransactionSuccessful();
        } finally {
            db().endTransaction();
        }
    }

    // --- small things ---

    static int kindOf(int media) {
        switch (media) {
            case Records.PHOTO:
                return TGHubHistoryStore.KIND_PHOTO;
            case Records.VIDEO:
                return TGHubHistoryStore.KIND_VIDEO;
            case Records.ROUND:
            case Records.VOICE:
                return TGHubHistoryStore.KIND_VOICE;
            case Records.FILE:
                return TGHubHistoryStore.KIND_FILE;
            case Records.MUSIC:
                return TGHubHistoryStore.KIND_MUSIC;
            case Records.GIF:
                return TGHubHistoryStore.KIND_GIF;
            default:
                return TGHubHistoryStore.KIND_TEXT;
        }
    }

    /** The records' kinds behind one of the history's, sorted. */
    static ArrayList<Integer> kindsOf(int kind) {
        final ArrayList<Integer> result = new ArrayList<>();
        for (int media = Records.PHOTO; media <= Records.GIF; media++) {
            if (kindOf(media) == kind) {
                result.add(media);
            }
        }
        return result;
    }

    private static TLRPC.Message message(long dialogId, byte[] data) {
        final TLRPC.Message message = TGHubHistoryStore.deserialize(data);
        if (message != null) {
            message.dialog_id = dialogId;
        }
        return message;
    }

    /** The key of a saved deleted message, null: there is none. */
    Records.MsgKey deletedKey(long dialogId, int id) {
        final TLRPC.Message message = message(dialogId, blob("SELECT data FROM deleted WHERE dialog_id = " + dialogId + " AND mid = " + id));
        return message == null || message.peer_id == null || message.date <= 0 ? null : Translator.key(message);
    }

    private byte[] blob(String sql) {
        try (Cursor cursor = db().rawQuery(sql, null)) {
            return cursor.moveToNext() ? cursor.getBlob(0) : null;
        }
    }

    private long number(String sql) {
        try (Cursor cursor = db().rawQuery(sql, null)) {
            return cursor.moveToNext() ? cursor.getLong(0) : 0;
        }
    }

    static String hex(byte[] bytes) {
        final StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            result.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        return result.toString();
    }
}
