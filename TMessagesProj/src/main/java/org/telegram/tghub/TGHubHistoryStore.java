package org.telegram.tghub;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tghub.sync.Translator;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;

/**
 * The account's own database of the message history, {@code tghub.db} in the account's folder (next to Telegram's
 * {@code cache4.db}), and its copies of media in {@code tghub_deleted/}. Separate from {@code cache4.db}: Telegram's
 * database recovery would not carry tables of ours over. Deleted when the account logs out.
 *
 * <p>Android's SQLite, thread-safe; called from the storage queue, the loading of messages and the settings screens.
 */
public final class TGHubHistoryStore {

    /** Kinds of saved data, for "Использование памяти". */
    public static final int KIND_TEXT = 0;
    public static final int KIND_PHOTO = 1;
    public static final int KIND_VIDEO = 2;
    public static final int KIND_FILE = 3;
    public static final int KIND_VOICE = 4;
    public static final int KIND_MUSIC = 5;
    public static final int KIND_GIF = 6;
    public static final int KIND_COUNT = 7;

    static final int VERSION = 9;
    private static final TGHubHistoryStore[] instances = new TGHubHistoryStore[UserConfig.MAX_ACCOUNT_COUNT];

    public static TGHubHistoryStore getInstance(int account) {
        TGHubHistoryStore store = instances[account];
        if (store == null) {
            synchronized (TGHubHistoryStore.class) {
                store = instances[account];
                if (store == null) {
                    instances[account] = store = new TGHubHistoryStore(account);
                }
            }
        }
        return store;
    }

    /** One saved message: the message as it was, and its copied media. */
    public static final class Saved {
        public long rowId;
        public long dialogId;
        public int mid;
        public long topicId;
        public int chatType;
        public int savedAt;
        public boolean burned;
        public boolean mediaCleared;
        public String mediaPath;
        public int mediaKind;
        public long mediaSize;
        public TLRPC.Message message;
        /** An earlier version of an edited message. */
        public boolean edit;
        /** Saved by another device only: Telegram does not know its media (TGHub Sync). */
        public boolean received;
    }

    private final int account;
    private SQLiteDatabase database;
    /** What TGHub Sync keeps in the same database; nothing without a connection. */
    final TGHubSyncStore sync = new TGHubSyncStore(this);

    private TGHubHistoryStore(int account) {
        this.account = account;
    }

    /** The account's folder, as {@code MessagesStorage.openDatabase} picks it. */
    public static File accountDir(int account) {
        File dir = ApplicationLoader.getFilesDirFixed();
        if (account != 0) {
            dir = new File(dir, "account" + account + "/");
        }
        return dir;
    }

    public File mediaDir() {
        final File dir = new File(accountDir(account), "tghub_deleted");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    synchronized SQLiteDatabase db() {
        if (database == null || !database.isOpen()) {
            final File dir = accountDir(account);
            dir.mkdirs();
            final SQLiteDatabase opened = SQLiteDatabase.openOrCreateDatabase(new File(dir, "tghub.db"), null);
            try {
                if (opened.getVersion() < VERSION) {
                    upgrade(opened);
                }
            } catch (RuntimeException | Error e) {
                opened.close(); // nothing is read or written under the old schema: the next call tries again
                throw e;
            }
            database = opened;
        }
        return database;
    }

    /** All or nothing: what is saved must outlive an update that is interrupted. */
    static void upgrade(SQLiteDatabase database) {
        database.beginTransaction();
        try {
            final int version = database.getVersion();
            if (version < 3) {
                database.execSQL("CREATE TABLE IF NOT EXISTS deleted (dialog_id INTEGER, mid INTEGER, topic_id INTEGER, chat_type INTEGER, date INTEGER, saved_at INTEGER, burned INTEGER, is_deleted INTEGER, viewed INTEGER, media_cleared INTEGER, data BLOB, media_path TEXT, media_kind INTEGER, media_size INTEGER, text TEXT, PRIMARY KEY(dialog_id, mid))");
                database.execSQL("CREATE INDEX IF NOT EXISTS deleted_saved_at ON deleted(chat_type, saved_at)");
                database.execSQL("CREATE TABLE IF NOT EXISTS edits (id INTEGER PRIMARY KEY AUTOINCREMENT, dialog_id INTEGER, mid INTEGER, chat_type INTEGER, saved_at INTEGER, media_cleared INTEGER, data BLOB, media_path TEXT, media_kind INTEGER, media_size INTEGER, text TEXT)");
                database.execSQL("CREATE INDEX IF NOT EXISTS edits_message ON edits(dialog_id, mid)");
                database.execSQL("CREATE INDEX IF NOT EXISTS edits_saved_at ON edits(chat_type, saved_at)");
                // version 2: per-chat exceptions (docs/spec/chat-exceptions.md), kept until logout like the rest
                database.execSQL("CREATE TABLE IF NOT EXISTS exceptions (dialog_id INTEGER PRIMARY KEY, save INTEGER, read INTEGER, typing INTEGER)");
                // version 3: copies the chat's row in the list no longer shows (TGHubDeletedPreview)
                addColumn(database, "deleted", "preview_hidden", "INTEGER");
            }
            if (version < 4) {
                TGHubSyncStore.createTables(database);
            }
            if (version < 5) {
                TGHubSyncStore.addDevices(database);
            }
            TGHubSyncStore.addTimes(database); // version 6
            // version 7: docs/spec/read-date-last-seen.md, one row per person, on this device only
            database.execSQL("CREATE TABLE IF NOT EXISTS read_dates (user_id INTEGER PRIMARY KEY, min_id INTEGER, max_id INTEGER, after INTEGER, date INTEGER)");
            database.execSQL("CREATE TABLE IF NOT EXISTS last_seen (user_id INTEGER PRIMARY KEY, date INTEGER, reason INTEGER)");
            // version 8: docs/spec/interface.md, "Дата создания аккаунта и город DC", one row per person, on this device only
            database.execSQL("CREATE TABLE IF NOT EXISTS registrations (user_id INTEGER PRIMARY KEY, month TEXT, month_date INTEGER, country TEXT, country_date INTEGER)");
            // version 9: docs/spec/message-history.md, "Непрочитанное удалённое"; what is there already counts as seen
            addColumn(database, "deleted", "unseen", "INTEGER");
            addColumn(database, "deleted", "unseen_topic", "INTEGER");
            database.execSQL("CREATE INDEX IF NOT EXISTS deleted_unseen ON deleted(dialog_id) WHERE unseen = 1");
            database.setVersion(VERSION);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    /**
     * The builds before Sync updated without a transaction: one that was interrupted has left the column but not the
     * version, and SQLite refuses to add a column twice.
     */
    static void addColumn(SQLiteDatabase database, String table, String column, String type) {
        try (Cursor cursor = database.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (cursor.moveToNext()) {
                if (column.equalsIgnoreCase(cursor.getString(1))) {
                    return;
                }
            }
        }
        database.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
    }

    // --- serialization ---

    static byte[] serialize(TLRPC.Message message) {
        final SerializedData data = new SerializedData(message.getObjectSize());
        message.serializeToStream(data);
        final byte[] bytes = data.toByteArray();
        data.cleanup();
        return bytes;
    }

    static TLRPC.Message deserialize(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        final SerializedData data = new SerializedData(bytes);
        try {
            return TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        } finally {
            data.cleanup();
        }
    }

    // --- writing ---

    /**
     * Saves a deleted message, or (isDeleted false) a self-destructing medium kept after it was viewed. A second save
     * of the same message only marks a kept medium deleted, or a deleted one burned. Returns whether it was new.
     * The three facts mean the same on all platforms (docs/spec/message-history.md): burned, opened or out of time but
     * kept; viewed, the sender was told; is_deleted, deleted in the chat.
     */
    public boolean insertDeleted(long dialogId, long topicId, int chatType, int savedAt, boolean burned, boolean isDeleted, boolean kept, TLRPC.Message message, String mediaPath, int mediaKind, long mediaSize) {
        try {
            final ContentValues values = new ContentValues();
            values.put("dialog_id", dialogId);
            values.put("mid", message.id);
            values.put("topic_id", topicId);
            values.put("chat_type", chatType);
            values.put("date", message.date);
            values.put("saved_at", savedAt);
            values.put("burned", burned ? 1 : 0);
            values.put("is_deleted", isDeleted ? 1 : 0);
            values.put("viewed", 0);
            values.put("kept", kept ? 1 : 0);
            values.put("media_cleared", 0);
            values.put("data", serialize(message));
            values.put("media_path", mediaPath);
            values.put("media_kind", mediaKind);
            values.put("media_size", mediaSize);
            values.put("text", message.message);
            if (db().insertWithOnConflict("deleted", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1) {
                TGHubSync.changed(account);
                return true;
            }
            final boolean taken = takeOver(dialogId, message, mediaPath, mediaKind, mediaSize);
            if (isDeleted) {
                db().execSQL("UPDATE deleted SET is_deleted = 1, captured = " + TGHubSyncStore.FIRST_SAVED + ", passed = 0, saved_at = ? WHERE dialog_id = ? AND mid = ? AND is_deleted = 0", new Object[]{savedAt, dialogId, message.id});
            }
            if (burned) {
                db().execSQL("UPDATE deleted SET burned = 1, passed = 0 WHERE dialog_id = ? AND mid = ? AND burned = 0", new Object[]{dialogId, message.id});
            }
            TGHubSync.changed(account);
            return taken;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    /**
     * This device has saved a message that had come from another one (TGHub Sync): from now on it is its own, with what
     * Telegram knows of it. Returns whether it was so.
     */
    private boolean takeOver(long dialogId, TLRPC.Message message, String mediaPath, int mediaKind, long mediaSize) {
        final String where = "dialog_id = " + dialogId + " AND mid = " + message.id + " AND received = 1";
        db().execSQL("UPDATE deleted SET hidden = 0 WHERE hidden = " + TGHubSyncStore.GONE + " AND " + where);
        final ContentValues values = new ContentValues();
        values.put("data", serialize(message));
        values.put("text", message.message);
        values.put("media_kind", mediaKind);
        values.put("received", 0);
        values.put("gone_at", 0);
        values.putNull("gone_by");
        values.putNull("words");
        values.put("passed", 0);
        if (mediaPath != null) {
            deleteFilesOf("deleted", where, null);
            values.put("media_path", mediaPath);
            values.put("media_size", mediaSize);
            values.put("media_cleared", 0);
            values.put("media_hidden", 0);
            values.put("fetched", 0);
            values.put("upload", 0);
        }
        return db().update("deleted", values, where, null) > 0;
    }

    /** "Отметить просмотренным" was sent for a kept self-destructing medium. */
    public void setViewed(long dialogId, int mid) {
        try {
            db().execSQL("UPDATE deleted SET viewed = 1, passed = 0 WHERE dialog_id = ? AND mid = ? AND viewed <> 1", new Object[]{dialogId, mid});
            TGHubSync.changed(account);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Returns the row, or -1. */
    public long insertEdit(long dialogId, int chatType, int savedAt, TLRPC.Message message, String mediaPath, int mediaKind, long mediaSize) {
        try {
            final ContentValues values = new ContentValues();
            values.put("dialog_id", dialogId);
            values.put("mid", message.id);
            values.put("chat_type", chatType);
            values.put("saved_at", savedAt);
            values.put("media_cleared", 0);
            values.put("data", serialize(message));
            values.put("media_path", mediaPath);
            values.put("media_kind", mediaKind);
            values.put("media_size", mediaSize);
            values.put("text", message.message);
            for (Saved other : listEdits(dialogId, message.id)) {
                if (other.received && Translator.versionKey(other.message).equals(Translator.versionKey(message))) {
                    removeEdit(other.rowId); // it had come from another device before
                }
            }
            final long row = db().insert("edits", null, values);
            TGHubSync.changed(account);
            return row;
        } catch (Exception e) {
            FileLog.e(e);
            return -1;
        }
    }

    /** Whether a saved message or version uses this file; true also when that cannot be told. */
    boolean hasFile(String path) {
        try (Cursor cursor = db().rawQuery("SELECT 1 FROM deleted WHERE media_path = ?1 UNION ALL SELECT 1 FROM edits WHERE media_path = ?1 LIMIT 1", new String[]{path})) {
            return cursor.moveToNext();
        } catch (Exception e) {
            FileLog.e(e);
            return true;
        }
    }

    /**
     * The file of a deleted message (row 0) or of an earlier version that was saved without it. False: it is not there any
     * more, has a file, or its media was cleared or erased meanwhile.
     */
    boolean setFile(long dialogId, int mid, long row, String path, long size) {
        try {
            final ContentValues values = new ContentValues();
            values.put("media_path", path);
            values.put("media_size", size);
            values.put("passed", 0); // to the other devices: its record once more, then the file
            values.put("upload", TGHubSyncStore.WHOLE); // in one step: the queue of Sync may look at the row right after it
            final String table = row == 0 ? "deleted" : "edits", where = row == 0 ? "dialog_id = " + dialogId + " AND mid = " + mid : "rowid = " + row;
            final boolean set = db().update(table, values, where + " AND media_path IS NULL AND received = 0 AND hidden = 0 AND media_hidden = 0 AND media_cleared = 0", null) > 0;
            if (set) {
                TGHubSync.changed(account);
            }
            return set;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    // --- reading ---

    private static Saved readSaved(Cursor cursor, boolean edit) {
        final Saved saved = new Saved();
        saved.edit = edit;
        int i = 0;
        saved.rowId = cursor.getLong(i++);
        saved.dialogId = cursor.getLong(i++);
        saved.mid = cursor.getInt(i++);
        saved.topicId = edit ? 0 : cursor.getLong(i++);
        saved.chatType = cursor.getInt(i++);
        saved.savedAt = cursor.getInt(i++);
        saved.burned = !edit && cursor.getInt(i++) != 0;
        saved.mediaCleared = cursor.getInt(i++) != 0;
        saved.message = deserialize(cursor.getBlob(i++));
        saved.mediaPath = cursor.isNull(i) ? null : cursor.getString(i);
        i++;
        saved.mediaKind = cursor.getInt(i++);
        saved.mediaSize = cursor.getLong(i++);
        saved.received = cursor.getInt(i) != 0;
        return saved;
    }

    private static final String DELETED_COLUMNS = "rowid, dialog_id, mid, topic_id, chat_type, saved_at, burned, media_cleared OR media_hidden, data, media_path, media_kind, media_size, received";
    private static final String EDIT_COLUMNS = "id, dialog_id, mid, chat_type, saved_at, media_cleared OR media_hidden, data, media_path, media_kind, media_size, received";

    /** Saved deleted messages of a chat with ids in [minId, maxId], newest first. */
    public ArrayList<Saved> loadDeleted(long dialogId, int minId, int maxId, int limit) {
        final ArrayList<Saved> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT " + DELETED_COLUMNS + " FROM deleted WHERE dialog_id = ? AND hidden = 0 AND is_deleted = 1 AND mid >= ? AND mid <= ? ORDER BY mid DESC LIMIT " + limit,
            new String[]{Long.toString(dialogId), Integer.toString(minId), Integer.toString(maxId)})) {
            while (cursor.moveToNext()) {
                final Saved saved = readSaved(cursor, false);
                if (saved.message != null) {
                    result.add(saved);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** All saved deleted messages of a chat, newest first, optionally only those whose text has {@code query}. */
    public ArrayList<Saved> listDeleted(long dialogId, String query) {
        final ArrayList<Saved> result = new ArrayList<>();
        final boolean filter = query != null && !query.isEmpty();
        try (Cursor cursor = filter
            ? db().rawQuery("SELECT " + DELETED_COLUMNS + " FROM deleted WHERE dialog_id = ? AND hidden = 0 AND is_deleted = 1 AND text LIKE ? ORDER BY mid DESC", new String[]{Long.toString(dialogId), "%" + query + "%"})
            : db().rawQuery("SELECT " + DELETED_COLUMNS + " FROM deleted WHERE dialog_id = ? AND hidden = 0 AND is_deleted = 1 ORDER BY mid DESC", new String[]{Long.toString(dialogId)})) {
            while (cursor.moveToNext()) {
                final Saved saved = readSaved(cursor, false);
                if (saved.message != null) {
                    result.add(saved);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** The newest saved deleted messages of a chat that its row in the chat list may show, newest first. */
    ArrayList<Saved> listForPreview(long dialogId, int limit) {
        final ArrayList<Saved> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT " + DELETED_COLUMNS + " FROM deleted WHERE dialog_id = ? AND hidden = 0 AND is_deleted = 1 AND preview_hidden IS NULL ORDER BY mid DESC LIMIT " + limit, new String[]{Long.toString(dialogId)})) {
            while (cursor.moveToNext()) {
                final Saved saved = readSaved(cursor, false);
                if (saved.message != null) {
                    saved.message.dialog_id = dialogId;
                    result.add(saved);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** Chats that have saved deleted messages. */
    ArrayList<Long> chatsWithDeleted() {
        final ArrayList<Long> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT DISTINCT dialog_id FROM deleted WHERE hidden = 0", null)) {
            while (cursor.moveToNext()) {
                result.add(cursor.getLong(0));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** The user cleared the chat: its row does not show the copies there are now. */
    void hidePreview(long dialogId) {
        try {
            db().execSQL("UPDATE deleted SET preview_hidden = 1 WHERE dialog_id = ?", new Object[]{dialogId});
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Whether this message is saved as deleted. */
    public boolean isSavedDeleted(long dialogId, int mid) {
        try (Cursor cursor = db().rawQuery("SELECT 1 FROM deleted WHERE dialog_id = ? AND mid = ? AND hidden = 0 AND is_deleted = 1", new String[]{Long.toString(dialogId), Integer.toString(mid)})) {
            return cursor.moveToNext();
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    public Saved getDeleted(long dialogId, int mid) {
        try (Cursor cursor = db().rawQuery("SELECT " + DELETED_COLUMNS + " FROM deleted WHERE dialog_id = ? AND mid = ? AND hidden = 0", new String[]{Long.toString(dialogId), Integer.toString(mid)})) {
            if (cursor.moveToNext()) {
                return readSaved(cursor, false);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    /**
     * Ids of the chat's saved messages: [0] deleted, [1] burned (kept self-destructing media), [2] marked viewed, [3] of
     * these the ones that were marked on another device (viewed = 2).
     */
    public HashSet<Integer>[] deletedIds(long dialogId) {
        @SuppressWarnings("unchecked")
        final HashSet<Integer>[] result = new HashSet[]{new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>()};
        try (Cursor cursor = db().rawQuery("SELECT mid, burned, is_deleted, viewed FROM deleted WHERE dialog_id = ? AND hidden = 0", new String[]{Long.toString(dialogId)})) {
            while (cursor.moveToNext()) {
                if (cursor.getInt(2) != 0) {
                    result[0].add(cursor.getInt(0));
                }
                if (cursor.getInt(1) != 0) {
                    result[1].add(cursor.getInt(0));
                }
                if (cursor.getInt(3) != 0) {
                    result[2].add(cursor.getInt(0));
                }
                if (cursor.getInt(3) == 2) {
                    result[3].add(cursor.getInt(0));
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** Ids of the chat's messages that have saved versions. */
    public HashSet<Integer> editedIds(long dialogId) {
        final HashSet<Integer> result = new HashSet<>();
        try (Cursor cursor = db().rawQuery("SELECT DISTINCT mid FROM edits WHERE dialog_id = ? AND hidden = 0", new String[]{Long.toString(dialogId)})) {
            while (cursor.moveToNext()) {
                result.add(cursor.getInt(0));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** The saved versions of a message, oldest first. */
    public ArrayList<Saved> listEdits(long dialogId, int mid) {
        final ArrayList<Saved> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT " + EDIT_COLUMNS + " FROM edits WHERE dialog_id = ? AND mid = ? AND hidden = 0 ORDER BY id ASC", new String[]{Long.toString(dialogId), Integer.toString(mid)})) {
            while (cursor.moveToNext()) {
                final Saved saved = readSaved(cursor, true);
                if (saved.message != null) {
                    result.add(saved);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        // By their own dates: one that came from another device was not saved here in its turn
        java.util.Collections.sort(result, (a, b) -> Integer.compare(Translator.versionDate(a.message), Translator.versionDate(b.message)));
        return result;
    }

    // --- removing ---

    private static void deleteFile(String path) {
        if (path != null) {
            new File(path).delete();
        }
    }

    private void deleteFilesOf(String table, String where, String[] args) {
        try (Cursor cursor = db().rawQuery("SELECT media_path FROM " + table + " WHERE media_path IS NOT NULL AND " + where, args)) {
            while (cursor.moveToNext()) {
                deleteFile(cursor.getString(0));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /**
     * Kept messages of secret chats are still Telegram's own: when their records go, so do they (see
     * {@link TGHubHistory#dropSecretOriginals}). Called before the rows are deleted; storage queue.
     */
    private void dropSecretOriginals(String where, String[] args) {
        final java.util.HashMap<Long, ArrayList<Integer>> secret = new java.util.HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT dialog_id, mid FROM deleted WHERE is_deleted = 1 AND " + where, args)) {
            while (cursor.moveToNext()) {
                final long dialogId = cursor.getLong(0);
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    ArrayList<Integer> mids = secret.get(dialogId);
                    if (mids == null) {
                        secret.put(dialogId, mids = new ArrayList<>());
                    }
                    mids.add(cursor.getInt(1));
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        for (java.util.Map.Entry<Long, ArrayList<Integer>> entry : secret.entrySet()) {
            TGHubHistory.dropSecretOriginals(account, entry.getKey(), entry.getValue());
        }
    }

    /**
     * "Удалить у себя" on a saved deleted message: the copy, its media and its versions. {@code everywhere}: on the
     * user's other devices too, if TGHub Sync is connected; otherwise it only does not come back from them.
     */
    public void removeDeleted(long dialogId, int mid, boolean everywhere) {
        final String[] args = {Long.toString(dialogId), Integer.toString(mid)};
        erasing("dialog_id = ? AND mid = ?", "dialog_id = ? AND mid = ?", args, everywhere, false);
        dropSecretOriginals("dialog_id = ? AND mid = ?", args);
        deleteFilesOf("deleted", "dialog_id = ? AND mid = ?", args);
        deleteFilesOf("edits", "dialog_id = ? AND mid = ?", args);
        try {
            db().delete("deleted", "dialog_id = ? AND mid = ?", args);
            db().delete("edits", "dialog_id = ? AND mid = ?", args);
        } catch (Exception e) {
            FileLog.e(e);
        }
        TGHubDeletedPreview.onRemoved(account, dialogId);
    }

    private void removeEdit(long rowId) {
        final String[] args = {Long.toString(rowId)};
        deleteFilesOf("edits", "id = ?", args);
        try {
            db().delete("edits", "id = ?", args);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** The user erases one saved version. */
    public void eraseEdit(long rowId, boolean everywhere) {
        erasing(null, "id = ?", new String[]{Long.toString(rowId)}, everywhere, false);
        removeEdit(rowId);
    }

    /** Tells TGHub Sync, if it is connected, before rows go because the user wants it. */
    private void erasing(String deleted, String edits, String[] args, boolean everywhere, boolean all) {
        try {
            sync.erasing(deleted, edits, args, everywhere, all ? now() : null, UserConfig.getInstance(account).getClientUserId());
            TGHubSync.changed(account);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private Long now() {
        return (long) ConnectionsManager.getInstance(account).getCurrentTime();
    }

    /** Retention: removes what was saved before {@code before} in chats of this type. */
    public int removeOlder(int chatType, int before) {
        try {
            if (sync.agePaused()) {
                return 0; // another device may have set these terms: the user has not confirmed them yet
            }
        } catch (Exception e) {
            FileLog.e(e);
            return 0;
        }
        if (chatType == TGHubHistorySettings.CHAT_PRIVATE) {
            deleteTimes("date < " + before);
        }
        final String where = "chat_type = ? AND saved_at < ? AND hidden = 0"; // what another device erased waits for its own deletion
        final String[] args = {Integer.toString(chatType), Integer.toString(before)};
        dropSecretOriginals(where, args);
        deleteFilesOf("deleted", where, args);
        deleteFilesOf("edits", where, args);
        int count = 0;
        try {
            count += db().delete("deleted", where, args);
            count += db().delete("edits", where, args);
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (count > 0) {
            TGHubDeletedPreview.onRemoved(account, 0);
        }
        return count;
    }

    // --- usage ---

    /**
     * Sizes in bytes by kind ({@link #KIND_TEXT} … {@link #KIND_GIF}), of one chat or (dialogId 0) of all; when
     * {@code chatType} ≥ 0, only of chats of that type.
     */
    public long[] sizes(long dialogId, int chatType) {
        final long[] sizes = new long[KIND_COUNT];
        final String where = dialogId != 0 ? " WHERE hidden = 0 AND dialog_id = " + dialogId : chatType >= 0 ? " WHERE hidden = 0 AND chat_type = " + chatType : " WHERE hidden = 0";
        for (String table : new String[]{"deleted", "edits"}) {
            try (Cursor cursor = db().rawQuery("SELECT media_kind, SUM(CASE WHEN media_cleared = 0 THEN media_size ELSE 0 END), SUM(LENGTH(data)) FROM " + table + where + " GROUP BY media_kind", null)) {
                while (cursor.moveToNext()) {
                    final int kind = cursor.getInt(0);
                    if (kind > 0 && kind < KIND_COUNT) {
                        sizes[kind] += cursor.getLong(1);
                    }
                    sizes[KIND_TEXT] += cursor.getLong(2);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return sizes;
    }

    /**
     * The kinds of which something is saved, of one chat or (dialogId 0) of all: also media whose file is not on this
     * device, because it was never loaded. Not media that was cleared.
     */
    public boolean[] kinds(long dialogId) {
        final boolean[] kinds = new boolean[KIND_COUNT];
        for (String table : new String[]{"deleted", "edits"}) {
            try (Cursor cursor = db().rawQuery("SELECT media_kind, SUM(media_cleared = 0) FROM " + table + " WHERE hidden = 0" + (dialogId != 0 ? " AND dialog_id = " + dialogId : "") + " GROUP BY media_kind", null)) {
                while (cursor.moveToNext()) {
                    final int kind = cursor.getInt(0);
                    if (kind > 0 && kind < KIND_COUNT) {
                        kinds[kind] |= cursor.getInt(1) != 0;
                    }
                    kinds[KIND_TEXT] = true;
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return kinds;
    }

    /** Chats with saved data of a type, by size, largest first: {dialogId, bytes}. */
    public ArrayList<long[]> chatsBySize(int chatType) {
        final ArrayList<long[]> result = new ArrayList<>();
        try (Cursor cursor = db().rawQuery("SELECT dialog_id, SUM(size) AS total FROM (" +
            "SELECT dialog_id, LENGTH(data) + CASE WHEN media_cleared = 0 THEN media_size ELSE 0 END AS size FROM deleted WHERE hidden = 0 AND chat_type = ? UNION ALL " +
            "SELECT dialog_id, LENGTH(data) + CASE WHEN media_cleared = 0 THEN media_size ELSE 0 END AS size FROM edits WHERE hidden = 0 AND chat_type = ?) GROUP BY dialog_id ORDER BY total DESC",
            new String[]{Integer.toString(chatType), Integer.toString(chatType)})) {
            while (cursor.moveToNext()) {
                result.add(new long[]{cursor.getLong(0), cursor.getLong(1)});
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /**
     * Clears saved data of these kinds, of one chat or (dialogId 0) of all. Media kinds: the copies go, the messages
     * stay with a stub; {@link #KIND_TEXT}: the saved messages and versions go entirely. {@code everywhere} as in
     * {@link #removeDeleted}.
     */
    public void clear(long dialogId, boolean[] kinds, boolean everywhere) {
        final String chat = " AND hidden = 0" + (dialogId != 0 ? " AND dialog_id = " + dialogId : "");
        if (everywhere && !kinds[KIND_TEXT]) { // all kinds at once: what stays of a message depends on all of them
            try {
                sync.erasingMedia(dialogId, kinds, now(), UserConfig.getInstance(account).getClientUserId());
                TGHubSync.changed(account);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        for (int kind = 1; kind < KIND_COUNT; kind++) {
            if (!kinds[kind]) {
                continue;
            }
            for (String table : new String[]{"deleted", "edits"}) {
                deleteFilesOf(table, "media_kind = " + kind + chat, null);
                try {
                    db().execSQL("UPDATE " + table + " SET media_cleared = 1, media_path = NULL WHERE media_kind = " + kind + chat);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
        if (kinds[KIND_TEXT]) {
            if (dialogId >= 0) {
                clearTimes(dialogId);
                clearRegistrations(dialogId);
            }
            final String where = "1 = 1" + chat;
            erasing(where, where, null, everywhere, true);
            dropSecretOriginals(where, null);
            for (String table : new String[]{"deleted", "edits"}) {
                deleteFilesOf(table, where, null);
                try {
                    db().execSQL("DELETE FROM " + table + " WHERE " + where);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
        TGHubDeletedPreview.onRemoved(account, dialogId);
    }

    /** "Очистить удалённые" in a chat. {@code everywhere}: with all that other devices have saved there until now. */
    public void clearDeleted(long dialogId, boolean everywhere) {
        final String deleted = "dialog_id = " + dialogId + " AND is_deleted = 1 AND hidden = 0";
        final String edits = "dialog_id = " + dialogId + " AND hidden = 0 AND mid IN (SELECT mid FROM deleted WHERE " + deleted + ")";
        erasing(deleted, edits, null, everywhere, true);
        dropSecretOriginals(deleted, null);
        deleteFilesOf("edits", edits, null);
        deleteFilesOf("deleted", deleted, null);
        try {
            db().execSQL("DELETE FROM edits WHERE " + edits);
            db().execSQL("DELETE FROM deleted WHERE " + deleted);
        } catch (Exception e) {
            FileLog.e(e);
        }
        TGHubDeletedPreview.onRemoved(account, dialogId);
    }

    // --- deleted before the user saw them (TGHubUnseen) ---

    /** {id, topic} of the unseen ones of a chat, 0: of all chats. */
    java.util.HashMap<Long, ArrayList<long[]>> unseen(long dialogId) {
        final java.util.HashMap<Long, ArrayList<long[]>> result = new java.util.HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT dialog_id, mid, unseen_topic FROM deleted WHERE unseen = 1 AND is_deleted = 1 AND hidden = 0" + (dialogId == 0 ? "" : " AND dialog_id = " + dialogId), null)) {
            while (cursor.moveToNext()) {
                ArrayList<long[]> chat = result.get(cursor.getLong(0));
                if (chat == null) {
                    result.put(cursor.getLong(0), chat = new ArrayList<>());
                }
                chat.add(new long[]{cursor.getLong(1), cursor.getLong(2)});
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    void setUnseen(long dialogId, int mid, long topicId) {
        setUnseen("unseen = 1, unseen_topic = " + topicId, "dialog_id = " + dialogId + " AND mid = " + mid);
    }

    void setSeen(long dialogId, int mid) {
        setUnseen("unseen = NULL", "unseen = 1 AND dialog_id = " + dialogId + " AND mid = " + mid);
    }

    /** All of a topic (0: of a chat without topics) up to this id. */
    void setSeen(long dialogId, long topicId, int maxId) {
        setUnseen("unseen = NULL", "unseen = 1 AND dialog_id = " + dialogId + " AND COALESCE(unseen_topic, 0) = " + topicId + " AND mid <= " + maxId);
    }

    void setAllSeen(long dialogId) {
        setUnseen("unseen = NULL", "unseen = 1 AND dialog_id = " + dialogId);
    }

    private void setUnseen(String values, String where) {
        try {
            db().execSQL("UPDATE deleted SET " + values + " WHERE " + where);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // --- per-chat exceptions ---

    /** All the account's chat exceptions: dialog id to {save, read, typing}. */
    public java.util.HashMap<Long, int[]> loadExceptions() {
        final java.util.HashMap<Long, int[]> result = new java.util.HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT dialog_id, save, read, typing FROM exceptions", null)) {
            while (cursor.moveToNext()) {
                result.put(cursor.getLong(0), new int[]{cursor.getInt(1), cursor.getInt(2), cursor.getInt(3)});
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    /** Stores a chat's exceptions; a chat with all three at the default is not stored. */
    public void putException(long dialogId, int[] values) {
        try {
            if (values[0] == 0 && values[1] == 0 && values[2] == 0) {
                db().delete("exceptions", "dialog_id = ?", new String[]{Long.toString(dialogId)});
                return;
            }
            final ContentValues row = new ContentValues();
            row.put("dialog_id", dialogId);
            row.put("save", values[0]);
            row.put("read", values[1]);
            row.put("typing", values[2]);
            db().insertWithOnConflict("exceptions", null, row, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // --- when people read, and were seen (TGHubReadDates, TGHubLastSeen) ---

    java.util.HashMap<Long, TGHubReadDates.Read> loadReadDates() {
        final java.util.HashMap<Long, TGHubReadDates.Read> result = new java.util.HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT user_id, min_id, max_id, after, date FROM read_dates", null)) {
            while (cursor.moveToNext()) {
                result.put(cursor.getLong(0), new TGHubReadDates.Read(cursor.getInt(1), cursor.getInt(2), cursor.getInt(3), cursor.getInt(4)));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    void putReadDate(long userId, TGHubReadDates.Read read) {
        try {
            db().execSQL("INSERT OR REPLACE INTO read_dates (user_id, min_id, max_id, after, date) VALUES (?, ?, ?, ?, ?)", new Object[]{userId, read.minId, read.maxId, read.after, read.date});
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    java.util.HashMap<Long, int[]> loadLastSeen() {
        final java.util.HashMap<Long, int[]> result = new java.util.HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT user_id, date, reason FROM last_seen", null)) {
            while (cursor.moveToNext()) {
                result.put(cursor.getLong(0), new int[]{cursor.getInt(1), cursor.getInt(2)});
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    void putLastSeen(long userId, int date, int reason) {
        try {
            db().execSQL("INSERT OR REPLACE INTO last_seen (user_id, date, reason) VALUES (?, ?, ?)", new Object[]{userId, date, reason});
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** "Очистить" for these times: of one person, or (0) of all. */
    void clearTimes(long userId) {
        deleteTimes(userId == 0 ? "1 = 1" : "user_id = " + userId);
    }

    private void deleteTimes(String where) {
        try {
            db().execSQL("DELETE FROM read_dates WHERE " + where);
            db().execSQL("DELETE FROM last_seen WHERE " + where);
        } catch (Exception e) {
            FileLog.e(e);
        }
        TGHubReadDates.forget(account);
        TGHubLastSeen.forget(account);
        TGHubReadDates.refresh(account);
    }

    // --- when an account was created, and the country of its number (TGHubRegistration) ---

    java.util.HashMap<Long, TGHubRegistration.Known> loadRegistrations() {
        final java.util.HashMap<Long, TGHubRegistration.Known> result = new java.util.HashMap<>();
        try (Cursor cursor = db().rawQuery("SELECT user_id, month, month_date, country, country_date FROM registrations", null)) {
            while (cursor.moveToNext()) {
                result.put(cursor.getLong(0), new TGHubRegistration.Known(cursor.isNull(1) ? null : cursor.getString(1), cursor.getInt(2), cursor.isNull(3) ? null : cursor.getString(3), cursor.getInt(4)));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    void putRegistration(long userId, TGHubRegistration.Known known) {
        try {
            db().execSQL("INSERT OR REPLACE INTO registrations (user_id, month, month_date, country, country_date) VALUES (?, ?, ?, ?, ?)", new Object[]{userId, known.month, known.monthDate, known.country, known.countryDate});
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Of one person, or (0) of all. */
    private void clearRegistrations(long userId) {
        try {
            db().execSQL("DELETE FROM registrations" + (userId == 0 ? "" : " WHERE user_id = " + userId));
        } catch (Exception e) {
            FileLog.e(e);
        }
        TGHubRegistration.clear(account, userId);
    }

    /** The account logged out (or a new one logs in to its slot): all of it goes. */
    public synchronized void wipe() {
        try {
            if (database != null && database.isOpen()) {
                database.close();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        database = null;
        final File dir = accountDir(account);
        SQLiteDatabase.deleteDatabase(new File(dir, "tghub.db"));
        final File media = new File(dir, "tghub_deleted");
        final File[] files = media.listFiles();
        if (files != null) {
            for (File file : files) {
                file.delete();
            }
        }
        media.delete();
    }
}
