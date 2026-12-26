package org.telegram.tghub;

import android.os.SystemClock;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.StatsController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Скачивать сразу" (spec docs/spec/media-download.md): new media is downloaded before its chat is opened, so that a
 * deleted message keeps its file; and what was on its way when its message was deleted or edited is downloaded to the
 * end. Telegram's own loader does it, with its lowest priority: the open chat and what the user presses go first. Nothing
 * is marked as read, viewed or listened to.
 */
public final class TGHubMediaAhead implements NotificationCenter.NotificationCenterDelegate, TGHubAheadQueue.Loader {

    /** Older messages are not downloaded at once, in seconds. */
    private static final int OLDEST = 24 * 60 * 60;

    private static final TGHubMediaAhead[] instances = new TGHubMediaAhead[UserConfig.MAX_ACCOUNT_COUNT];

    /** The files of deleted messages that are still coming: Telegram does not stop them with the message. */
    private static final Set<String> held = ConcurrentHashMap.newKeySet();

    private final int account;
    /** Whose media waits here: another user may log in in this place. */
    private long user;
    private final TGHubAheadQueue queue = new TGHubAheadQueue(this);
    private final Runnable check = queue::check;
    private final HashMap<String, Unfinished> unfinished = new HashMap<>();

    /** A file that is still coming, of a message that was saved without it. */
    private static final class Unfinished {
        final TLRPC.Message message;
        /** The messages that wait for it: one file may be in several. */
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        /** Of each: the saved version, or 0 for the deleted message itself. */
        final ArrayList<Long> rows = new ArrayList<>();
        /** The one download that may be begun for a deleted message was. */
        boolean begun;

        Unfinished(TLRPC.Message message) {
            this.message = message;
        }
    }

    private TGHubMediaAhead(int account) {
        this.account = account;
        final NotificationCenter center = NotificationCenter.getInstance(account);
        center.addObserver(this, NotificationCenter.fileLoaded);
        center.addObserver(this, NotificationCenter.fileLoadFailed);
        center.addObserver(this, NotificationCenter.didUpdateConnectionState);
    }

    /** Interface thread. */
    private static TGHubMediaAhead getInstance(int account) {
        if (instances[account] == null) {
            instances[account] = new TGHubMediaAhead(account);
        }
        final TGHubMediaAhead instance = instances[account];
        final long user = UserConfig.getInstance(account).getClientUserId();
        if (instance.user != user) {
            instance.user = user;
            instance.queue.clear();
            for (String name : instance.unfinished.keySet()) {
                held.remove(account + "_" + name);
            }
            instance.unfinished.clear();
        }
        return instance;
    }

    // --- what is wanted ---

    /** Whether media may be downloaded at once in the network of now. */
    static boolean isAllowed(int account) {
        if (!ApplicationLoader.isNetworkOnline()) {
            return false;
        }
        final int type = ApplicationLoader.getAutodownloadNetworkType();
        if (type != StatsController.TYPE_WIFI && TGHubHistorySettings.mediaAheadWifiOnly(account)) {
            return false;
        }
        return !isAutoDownloadOff(account) && (type != StatsController.TYPE_ROAMING || TGHubHistorySettings.mediaAheadRoaming(account));
    }

    /** Whether Telegram's own auto-download is off altogether for the network of now. */
    static boolean isAutoDownloadOff(int account) {
        final DownloadController controller = DownloadController.getInstance(account);
        final int type = ApplicationLoader.getAutodownloadNetworkType();
        final DownloadController.Preset preset = type == StatsController.TYPE_WIFI ? controller.wifiPreset : type == StatsController.TYPE_ROAMING ? controller.roamingPreset : controller.mobilePreset;
        return !preset.enabled;
    }

    /** Whether the settings want this message's media at once. */
    static boolean isWanted(int account, TLRPC.Message message) {
        if (message == null || message.out || message.id <= 0 || MessageObject.isEphemeralMessageId(message.id) || message.media == null || message.media.ttl_seconds != 0 || TGHubCopyRequests.isUnknown(message)) {
            return false; // one that destroys itself: as Telegram does
        }
        final int kind = TGHubHistorySettings.mediaBit(TGHubHistory.mediaKind(message));
        final long dialogId = MessageObject.getDialogId(message);
        if (kind == 0 || dialogId == 0 || DialogObject.isEncryptedDialog(dialogId) || message.date <= ConnectionsManager.getInstance(account).getCurrentTime() - OLDEST) {
            return false;
        }
        if (dialogId < 0 && MessagesController.getInstance(account).getChat(-dialogId) == null) {
            return false; // it cannot be told what kind of chat this is
        }
        if (!TGHubHistorySettings.keepsDeleted(account, dialogId) && !TGHubHistorySettings.keepsEdits(account, dialogId) || !TGHubHistorySettings.keepsMedia(account, dialogId, kind)) {
            return false;
        }
        final int type = TGHubHistorySettings.mediaType(account, dialogId);
        if ((TGHubHistorySettings.mediaAhead(account, type) & kind) == 0) {
            return false;
        }
        if ((kind & TGHubHistorySettings.BITS_LIMITED) == 0) {
            return true;
        }
        final long size = message.media.document == null ? 0 : message.media.document.size;
        return size > 0 && size <= TGHubHistorySettings.mediaAheadLimit(account, type) * 1024L * 1024L;
    }

    /** The size of a photo that {@code FileLoader.getPathToMessage} looks for. */
    private static TLRPC.PhotoSize photoSize(TLRPC.Message message) {
        return FileLoader.getClosestPhotoSizeWithSize(message.media.photo.sizes, AndroidUtilities.getPhotoSize(true), false, null, true);
    }

    /** The name under which the loader knows the message's file; null: there is none. */
    private static String name(TLRPC.Message message) {
        final String name;
        if (message.media == null) {
            return null;
        } else if (message.media.photo != null) {
            final TLRPC.PhotoSize size = photoSize(message);
            name = size == null || size.location == null ? null : FileLoader.getAttachFileName(size);
        } else {
            name = message.media.document == null ? null : FileLoader.getAttachFileName(message.media.document);
        }
        return name == null || name.isEmpty() ? null : name;
    }

    // --- new messages ---

    /** Hook where new messages are put into the storage ({@code MessagesController}: updates and differences). Any thread. */
    public static void onArrived(int account, List<TLRPC.Message> messages) {
        if (messages == null || !TGHubHistorySettings.saveMedia(account)) {
            return;
        }
        final ArrayList<TGHubAheadQueue.Item> items = new ArrayList<>();
        try {
            for (TLRPC.Message message : messages) {
                final String name = isWanted(account, message) ? name(message) : null;
                if (name != null) {
                    final int kind = TGHubHistory.mediaKind(message);
                    items.add(new TGHubAheadQueue.Item(name, MessageObject.getDialogId(message), message.id, message.date,
                        kind == TGHubHistoryStore.KIND_PHOTO || kind == TGHubHistoryStore.KIND_VOICE, message));
                }
            }
        } catch (RuntimeException e) {
            FileLog.e(e); // the messages themselves are more important
        }
        if (!items.isEmpty()) {
            AndroidUtilities.runOnUIThread(() -> {
                final TGHubMediaAhead ahead = getInstance(account);
                for (TGHubAheadQueue.Item item : items) {
                    ahead.queue.add(item);
                }
                ahead.queue.check();
            });
        }
    }

    /** The settings were changed, ours or (hook in {@code DownloadController}) Telegram's, or the network. */
    public static void onSettings(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            if (instances[account] != null) {
                getInstance(account).queue.check();
            }
        });
    }

    @Override
    public boolean allows() {
        return isAllowed(account);
    }

    @Override
    public long now() {
        return SystemClock.elapsedRealtime();
    }

    @Override
    public void wake(long after) {
        AndroidUtilities.cancelRunOnUIThread(check);
        AndroidUtilities.runOnUIThread(check, after);
    }

    @Override
    public void start(TGHubAheadQueue.Item item) {
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            // As it is now: it may have been deleted, edited or downloaded while it waited
            final TLRPC.Message message = stored(storage, item.dialogId, item.id);
            final boolean wanted = message != null && isWanted(account, message) && item.name.equals(name(message)) && !TGHubHistory.hasFile(account, message);
            final String parent = wanted ? parent(account, message) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (!queue.isActive(item)) {
                    return;
                }
                if (!wanted) {
                    queue.end(item.name);
                } else if (!FileLoader.getInstance(account).isLoadingFile(item.name)) { // or it would lose the priority it has
                    item.own = true;
                    load(message, parent);
                }
            });
        });
    }

    @Override
    public void stop(TGHubAheadQueue.Item item) {
        final TLRPC.Message message = (TLRPC.Message) item.message;
        if (unfinished.containsKey(item.name)) {
            return;
        }
        if (message.media.photo != null) {
            FileLoader.getInstance(account).cancelLoadFile(photoSize(message));
        } else {
            FileLoader.getInstance(account).cancelLoadFile(message.media.document);
        }
    }

    private static TLRPC.Message stored(MessagesStorage storage, long dialogId, int id) {
        SQLiteCursor cursor = null;
        try {
            cursor = storage.getDatabase().queryFinalized("SELECT data FROM messages_v2 WHERE uid = " + dialogId + " AND mid = " + id);
            if (cursor.next()) {
                final NativeByteBuffer data = cursor.byteBufferValue(0);
                if (data != null) {
                    final TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                    data.reuse();
                    if (message != null) {
                        message.dialog_id = dialogId;
                    }
                    return message;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
        return null;
    }

    /** What Telegram's own auto-download names as the origin of a file, for its references and for the cache. */
    private static String parent(int account, TLRPC.Message message) {
        final MessageObject object = new MessageObject(account, message, false, false);
        return "sent_" + (message.peer_id != null ? message.peer_id.channel_id : 0) + "_" + message.id + "_" + DialogObject.getPeerDialogId(message.peer_id) + "_" + object.type + "_" + object.getSize();
    }

    private void load(TLRPC.Message message, String parent) {
        final FileLoader loader = FileLoader.getInstance(account);
        if (message.media.photo != null) {
            loader.loadFile(ImageLocation.getForPhoto(photoSize(message), message.media.photo), parent, null, FileLoader.PRIORITY_LOW, 0);
        } else {
            TGHubBackgroundConnection.onPhoto(account, name(message));
            loader.loadFile(message.media.document, parent, FileLoader.PRIORITY_LOW, 0);
        }
    }

    // --- deleted before the file was here ---

    /**
     * A message was saved without its file, before Telegram deletes it: if the file is on its way, it comes to the end; if
     * it would have been downloaded at once, that is begun now, once. {@code row}: the saved version, 0 for a deleted
     * message. Storage queue.
     */
    static void onMissing(int account, TLRPC.Message message, long row) {
        if (message.media == null || message.media.ttl_seconds != 0 || TGHubCopyRequests.isUnknown(message)) {
            return;
        }
        final String name = name(message);
        if (name == null || !FileLoader.getInstance(account).isLoadingFile(name) && !(isAllowed(account) && isWanted(account, message))) {
            return;
        }
        final String parent = parent(account, message);
        held.add(account + "_" + name);
        AndroidUtilities.runOnUIThread(() -> {
            final TGHubMediaAhead ahead = getInstance(account);
            Unfinished item = ahead.unfinished.get(name);
            if (item == null) {
                ahead.unfinished.put(name, item = new Unfinished(message));
            }
            held.add(account + "_" + name);
            item.messages.add(message);
            item.rows.add(row);
            if (!FileLoader.getInstance(account).isLoadingFile(name)) {
                if (TGHubHistory.hasFile(account, message)) {
                    ahead.finish(name, true); // it has just come
                } else if (!item.begun && isAllowed(account) && isWanted(account, message) && ahead.begun(message.dialog_id) < TGHubAheadQueue.MOST_IN_CHAT) {
                    item.begun = true;
                    ahead.load(message, parent);
                } else {
                    ahead.finish(name, false);
                }
            }
        });
    }

    /** How many downloads of deleted messages of this chat were begun and still run: a whole chat may be deleted at once. */
    private int begun(long dialogId) {
        int count = 0;
        for (Unfinished item : unfinished.values()) {
            if (item.begun && item.message.dialog_id == dialogId) {
                count++;
            }
        }
        return count;
    }

    /** Hook where Telegram stops the downloads of deleted messages. Any thread. */
    public static boolean holds(int account, String name) {
        return held.contains(account + "_" + name);
    }

    private void finish(String name, boolean loaded) {
        final Unfinished item = unfinished.remove(name);
        if (item == null) {
            return;
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            if (loaded) {
                for (int i = 0; i < item.rows.size(); i++) {
                    TGHubHistory.onFileCame(account, item.messages.get(i), item.rows.get(i));
                }
            }
            held.remove(account + "_" + name);
        });
    }

    private void unfinishedFailed(String name, boolean stopped) {
        final Unfinished item = unfinished.get(name);
        if (item == null) {
            return;
        }
        if (stopped && !item.begun && isAllowed(account)) { // not by the server: the chat was closed, for one
            item.begun = true;
            load(item.message, parent(account, item.message));
        } else {
            finish(name, false);
        }
    }

    // --- how it went ---

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        getInstance(account); // another user may have logged in
        if (id == NotificationCenter.fileLoaded) {
            final String name = (String) args[0];
            finish(name, true);
            queue.end(name);
        } else if (id == NotificationCenter.fileLoadFailed) {
            final String name = (String) args[0];
            final boolean stopped = (Integer) args[1] == 1;
            unfinishedFailed(name, stopped);
            queue.failed(name, stopped);
        } else if (id == NotificationCenter.didUpdateConnectionState && !queue.isEmpty()) {
            queue.check(); // perhaps in another network
        }
    }
}
