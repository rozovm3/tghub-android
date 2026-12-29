package org.telegram.tghub;

import android.text.TextUtils;
import android.util.Base64;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TGHub: the history of deleted and edited messages (spec docs/spec/message-history.md), as in AyuGram.
 *
 * <p>Telegram's own deletion goes through as it is; before it, the message is copied from {@code cache4.db} into
 * {@link TGHubHistoryStore} (in the same storage queue task, so the row is still there). Saved messages are mixed
 * into the history when it loads ({@code MessagesController.processLoadedMessages}, after {@code putMessages}: they
 * never go back into Telegram's database) and stay in an open chat ({@code ChatActivity.processDeletedMessages}).
 * Which messages are saved copies is kept here, by chat, not in a field of {@code MessageObject}.
 *
 * <p>Only local: no request is made, media is copied only from what is downloaded.
 */
public final class TGHubHistory {

    /** Why messages are deleted. */
    public static final int REASON_SERVER = 0;
    public static final int REASON_OWN_KEPT = 1;
    public static final int REASON_AUTO = 2;

    private TGHubHistory() {
    }

    /** What is known of one chat: the ids of its saved deleted messages, burned ones, edited ones. */
    private static final class ChatState {
        final Set<Integer> deleted;
        final Set<Integer> burned;
        final Set<Integer> viewed;
        /** Of these, the ones marked on another device: it has told the sender, this one never does. */
        final Set<Integer> viewedElsewhere;
        final Set<Integer> edited;

        ChatState(HashSet<Integer>[] deletedIds, HashSet<Integer> editedIds) {
            deleted = synced(deletedIds[0]);
            burned = synced(deletedIds[1]);
            viewed = synced(deletedIds[2]);
            viewedElsewhere = synced(deletedIds[3]);
            edited = synced(editedIds);
        }

        private static Set<Integer> synced(HashSet<Integer> set) {
            final Set<Integer> result = ConcurrentHashMap.newKeySet();
            result.addAll(set);
            return result;
        }
    }

    @SuppressWarnings("unchecked")
    private static final ConcurrentHashMap<Long, ChatState>[] states = new ConcurrentHashMap[UserConfig.MAX_ACCOUNT_COUNT];

    private static ConcurrentHashMap<Long, ChatState> states(int account) {
        ConcurrentHashMap<Long, ChatState> map = states[account];
        if (map == null) {
            synchronized (TGHubHistory.class) {
                map = states[account];
                if (map == null) {
                    states[account] = map = new ConcurrentHashMap<>();
                }
            }
        }
        return map;
    }

    /** The chat's state, read from the database the first time (not on the UI thread: loading or capture does it). */
    private static ChatState state(int account, long dialogId) {
        final ConcurrentHashMap<Long, ChatState> map = states(account);
        ChatState state = map.get(dialogId);
        if (state == null) {
            state = read(account, dialogId);
            final ChatState previous = map.putIfAbsent(dialogId, state);
            if (previous != null) {
                state = previous;
            }
        }
        return state;
    }

    private static ChatState read(int account, long dialogId) {
        final TGHubHistoryStore store = TGHubHistoryStore.getInstance(account);
        return new ChatState(store.deletedIds(dialogId), store.editedIds(dialogId));
    }

    /** The chat's state if it is loaded (UI thread: no database). */
    private static ChatState peek(int account, long dialogId) {
        return states(account).get(dialogId);
    }

    // --- what the UI asks ---

    /** Whether this message is a saved copy of a deleted one. */
    public static boolean isDeleted(MessageObject message) {
        if (message == null || message.getId() == 0 || message.getId() < 0 && !DialogObject.isEncryptedDialog(message.getDialogId()) || message.scheduled) {
            return false;
        }
        final ChatState state = peek(message.currentAccount, message.getDialogId());
        return state != null && state.deleted.contains(message.getId());
    }

    /** {@link #isDeleted} by number; {@code dialogId} 0: in any chat but channels and supergroups, their messages are numbered together. Any thread. */
    static boolean isCopy(int account, long dialogId, int id) {
        if (id <= 0) {
            return false;
        }
        if (dialogId != 0) {
            final ChatState state = peek(account, dialogId);
            return state != null && state.deleted.contains(id);
        }
        for (java.util.Map.Entry<Long, ChatState> entry : states(account).entrySet()) {
            if (entry.getValue().deleted.contains(id)) {
                final long dialog = entry.getKey();
                final TLRPC.Chat chat = DialogObject.isChatDialog(dialog) ? MessagesController.getInstance(account).getChat(-dialog) : null;
                if (DialogObject.isUserDialog(dialog) || chat != null && !ChatObject.isChannel(chat)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Copies of this chat are about to be shown outside of it: they are known as such (storage queue). */
    static void know(int account, long dialogId) {
        state(account, dialogId);
    }

    /**
     * Whether a message Telegram has marked as deleted really leaves the chat. A kept one has that mark too, when the
     * chat list and the open chat share the object, but it is drawn and updated as any other.
     */
    public static boolean leaves(MessageObject message) {
        return message.deleted && !isDeleted(message);
    }

    /** Which signs {@link #decorateTime} adds by the state of the message: the cell measures the time anew when it changes. */
    public static int marks(MessageObject message) {
        return (isDeleted(message) ? 1 : 0) | (isBurned(message) ? 2 : 0);
    }

    /** The messages the server still has: the same list when none of them is a kept deleted one. */
    public static ArrayList<MessageObject> withoutDeleted(ArrayList<MessageObject> messages) {
        ArrayList<MessageObject> left = messages;
        for (MessageObject message : messages) {
            if (isDeleted(message)) {
                if (left == messages) {
                    left = new ArrayList<>(messages);
                }
                left.remove(message);
            }
        }
        return left;
    }

    /** Whether this message is a self-destructing medium kept after it would have disappeared. */
    public static boolean isBurned(MessageObject message) {
        if (message == null || message.getId() == 0) {
            return false;
        }
        final ChatState state = peek(message.currentAccount, message.getDialogId());
        return state != null && state.burned.contains(message.getId());
    }

    /** Whether earlier versions of this message are saved ("История изменений"). */
    public static boolean hasEdits(MessageObject message) {
        if (message == null || message.getId() <= 0) {
            return false;
        }
        final ChatState state = peek(message.currentAccount, message.getDialogId());
        return state != null && state.edited.contains(message.getId());
    }

    /** Whether this message is drawn half transparent ("Полупрозрачные удалённые"), also while it leaves the chat. */
    public static boolean drawsTranslucent(MessageObject message) {
        if (message == null || !isDeleted(message) && !(message.deleted && message.tghubTranslucent)) {
            return false;
        }
        message.tghubTranslucent = TGHubHistorySettings.translucentDeleted(message.currentAccount);
        return message.tghubTranslucent;
    }

    /** The marks drawn with "Иконки вместо меток" (as AyuGram Desktop does it, with our own signs); burned always. */
    public static final String ICON_EDITED = "✏️";
    public static final String ICON_DELETED = "🗑";
    public static final String ICON_BURNED = "🔥";

    /**
     * The time of a message's bubble with TGHub's marks ({@code ChatMessageCell}). With "Иконки вместо меток": "✏️"
     * in place of Telegram's "изменено" in every chat, "🗑" on a deleted message. Without: the "Метка изменённых" and
     * "Метка удалённых" texts ("изменено 🧹 12:00"). A kept self-destructing medium: "🔥" either way, before the
     * deleted mark if it was deleted as well.
     */
    public static CharSequence decorateTime(int account, MessageObject message, CharSequence time, boolean edited) {
        if (message == null || time == null) {
            return time;
        }
        final boolean burned = isBurned(message);
        final boolean deleted = isDeleted(message);
        final boolean icons = TGHubHistorySettings.iconsInsteadOfMarks(account);
        final String customEdited = edited ? (icons ? ICON_EDITED : TGHubHistorySettings.editedMark(account)) : null;
        if (!burned && !deleted && customEdited == null) {
            return time;
        }
        String text = time.toString();
        String editedLabel = null;
        if (edited) {
            final String original = LocaleController.getString(R.string.EditedMessage);
            if (text.startsWith(original)) {
                editedLabel = customEdited != null ? customEdited : original;
                text = text.substring(original.length()).trim();
            }
        }
        final String mark = deleted ? (icons ? ICON_DELETED : TGHubHistorySettings.deletedMark(account)) : null;
        final StringBuilder result = new StringBuilder();
        if (!TextUtils.isEmpty(editedLabel)) {
            result.append(editedLabel).append(' ');
        }
        if (burned) {
            result.append(ICON_BURNED).append(' ');
        }
        if (!TextUtils.isEmpty(mark)) {
            result.append(mark).append(' ');
        }
        return result.append(text).toString();
    }

    // --- own deletions ---

    private static final HashSet<String> keepNext = new HashSet<>();
    private static final HashSet<String> ownDeleting = new HashSet<>();
    private static final HashSet<String> serverDeleting = new HashSet<>();
    private static final HashSet<String> timerDeleting = new HashSet<>();

    /**
     * Hook where Telegram tells the open chats of a deletion that came from the server or a push
     * ({@code channelId} as in that notification: 0 for private chats and basic groups): only these, and the user's
     * own "Оставить у себя", stay in an open chat. Other deletions (local, internal) go as in Telegram. UI thread.
     */
    public static void onServerDeletion(int account, long channelId, ArrayList<Integer> ids) {
        if (ids == null || ids.isEmpty() || !TGHubHistorySettings.saveDeletedAnywhere(account)) {
            return;
        }
        for (Integer id : ids) {
            serverDeleting.add(key(account, channelId, id));
        }
        AndroidUtilities.runOnUIThread(() -> {
            for (Integer id : ids) {
                serverDeleting.remove(key(account, channelId, id));
            }
        });
    }

    private static String key(int account, long dialogId, int mid) {
        return account + "_" + dialogId + "_" + mid;
    }

    /** "Оставить у себя" was ticked in the delete dialog: the next deletion of these keeps them. UI thread. */
    public static void keepOnNextDeletion(int account, long dialogId, ArrayList<Integer> ids) {
        if (ids == null) {
            return;
        }
        for (Integer id : ids) {
            keepNext.add(key(account, dialogId, id));
        }
    }

    /**
     * Hook in {@code MessagesController.deleteMessages}, before Telegram's own deletion goes to the storage queue: the
     * user's own deletion. Only what "Оставить у себя" asked for is saved. UI thread.
     */
    public static void onOwnDeletion(int account, long dialogId, ArrayList<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        TGHubArrived.onOwnDeletion(account, dialogId, ids);
        final ArrayList<Integer> kept = new ArrayList<>();
        final ArrayList<Integer> savedCopies = new ArrayList<>();
        final ArrayList<Integer> erased = new ArrayList<>();
        final ChatState current = peek(account, dialogId);
        boolean timer = false;
        for (Integer id : ids) {
            final String key = key(account, dialogId, id);
            ownDeleting.add(key);
            timer |= timerDeleting.remove(key);
            if (keepNext.remove(key)) {
                kept.add(id);
            } else {
                if (current != null && current.deleted.contains(id)) {
                    savedCopies.add(id); // a saved deleted message deleted from the selection: gone from the saved ones too
                } else {
                    erased.add(id);
                }
            }
        }
        if (!savedCopies.isEmpty()) {
            removeForMe(account, dialogId, savedCopies, false); // only on this device: nobody has been asked about the others
        }
        if (!timer && !erased.isEmpty()) {
            TGHubSync.onOwnDeletion(account, dialogId, erased); // before Telegram's own deletion: the dates are still there
        }
        final int reason = timer ? REASON_AUTO : REASON_OWN_KEPT;
        if (!kept.isEmpty()) {
            final ChatState state = peek(account, dialogId);
            if (state != null) {
                state.deleted.addAll(kept);
            }
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> captureInStorage(account, dialogId, kept, reason));
        }
        AndroidUtilities.runOnUIThread(() -> {
            for (Integer id : ids) {
                ownDeleting.remove(key(account, dialogId, id));
            }
        });
    }

    // --- capture of deleted messages ---

    /**
     * Hook before Telegram's {@code markMessagesAsDeleted} in a storage queue task: saves the messages about to be
     * deleted. {@code dialogId} 0: ids of private chats and basic groups (updateDeleteMessages).
     */
    public static void captureInStorage(int account, long dialogId, ArrayList<Integer> ids, int reason) {
        if (ids == null || ids.isEmpty() || reason != REASON_OWN_KEPT && !TGHubHistorySettings.saveDeletedAnywhere(account)) {
            return;
        }
        final ArrayList<Integer> positive = new ArrayList<>();
        for (Integer id : ids) {
            if (id != null && id > 0) {
                positive.add(id);
            }
        }
        if (positive.isEmpty()) {
            return;
        }
        final String where = dialogId != 0 ? "uid = " + dialogId : "is_channel = 0";
        capture(account, String.format(Locale.US, "SELECT uid, data, mid FROM messages_v2 WHERE mid IN(%s) AND %s", TextUtils.join(",", positive), where), reason, dialogId, positive);
    }

    /** Hook before {@code updateChannelAvailableMessages} clears a channel's history up to {@code maxId}. */
    public static void captureChannelHistoryInStorage(int account, long channelId, int maxId) {
        if (!TGHubHistorySettings.saveDeletedAnywhere(account)) {
            return;
        }
        capture(account, String.format(Locale.US, "SELECT uid, data, mid FROM messages_v2 WHERE uid = %d AND mid <= %d AND mid > 0", -channelId, maxId), REASON_SERVER, 0, null);
    }

    /** {@code dialogId} and {@code ids}: the deletion, if it names its messages. */
    private static void capture(int account, String query, int reason, long dialogId, ArrayList<Integer> ids) {
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        final SQLiteDatabase database = storage.getDatabase();
        if (database == null) {
            return;
        }
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final HashSet<Integer> known = new HashSet<>();
        SQLiteCursor cursor = null;
        try {
            cursor = database.queryFinalized(query);
            while (cursor.next()) {
                final long did = cursor.longValue(0);
                known.add(cursor.intValue(2));
                if (DialogObject.isEncryptedDialog(did) || reason != REASON_OWN_KEPT && !TGHubHistorySettings.keepsDeleted(account, did)) {
                    continue;
                }
                final NativeByteBuffer data = cursor.byteBufferValue(1);
                if (data == null) {
                    continue;
                }
                final TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                if (message != null) {
                    message.readAttachPath(data, selfId);
                    message.dialog_id = did;
                }
                data.reuse();
                if (message == null || message instanceof TLRPC.TL_messageService || message.action != null && !(message.action instanceof TLRPC.TL_messageActionEmpty) || message.id <= 0) {
                    continue;
                }
                messages.add(message);
            }
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
        if (ids != null && reason == REASON_SERVER) {
            messages.addAll(keptAnyway(account, TGHubArrived.onDeleted(account, dialogId, ids, known)));
        }
        save(account, messages, reason);
    }

    /** Messages whose deletion came before them ({@link TGHubArrived}). Storage queue. */
    static void saveLate(int account, ArrayList<TLRPC.Message> messages) {
        save(account, keptAnyway(account, messages), REASON_SERVER);
    }

    /** Of deleted messages that Telegram's database does not have: those to be saved. */
    private static ArrayList<TLRPC.Message> keptAnyway(int account, ArrayList<TLRPC.Message> messages) {
        final ArrayList<TLRPC.Message> kept = new ArrayList<>();
        for (TLRPC.Message message : messages) {
            final long dialogId = MessageObject.getDialogId(message);
            if (dialogId != 0 && TGHubHistorySettings.keepsDeleted(account, dialogId) && !TGHubHistoryStore.getInstance(account).isSavedDeleted(dialogId, message.id)) {
                kept.add(message);
            }
        }
        if (!kept.isEmpty() && TGHubBackground.isOn()) {
            TGHubBackgroundStats.add(TGHubBackgroundStats.RESCUED, kept.size());
        }
        return kept;
    }

    private static void save(int account, ArrayList<TLRPC.Message> messages, int reason) {
        if (messages.isEmpty()) {
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        final HashMap<Long, ArrayList<Integer>> saved = new HashMap<>();
        final ArrayList<TLRPC.Message> withMedia = new ArrayList<>();
        for (TLRPC.Message message : messages) {
            if (saveDeleted(account, message.dialog_id, message, now, false, reason == REASON_OWN_KEPT)) {
                ArrayList<Integer> list = saved.get(message.dialog_id);
                if (list == null) {
                    saved.put(message.dialog_id, list = new ArrayList<>());
                }
                list.add(message.id);
            }
            if (mediaKind(message) != TGHubHistoryStore.KIND_TEXT) {
                withMedia.add(message); // saved before, too: its deletion may have come before Telegram dealt with it
            }
        }
        if (!withMedia.isEmpty()) {
            // Telegram deletes the files of deleted messages on its file queue after this task: once it has, the copies
            // go back, so that a message kept in an open chat still shows its media.
            storage.getStorageQueue().postRunnable(() -> FileLoader.getInstance(account).getFileLoaderQueue().postRunnable(() -> {
                for (TLRPC.Message message : withMedia) {
                    final TGHubHistoryStore.Saved item = TGHubHistoryStore.getInstance(account).getDeleted(message.dialog_id, message.id);
                    if (item != null && item.mediaPath != null && item.message != null) {
                        restoreMedia(account, item.message, new File(item.mediaPath), item.received);
                    }
                }
            }));
        }
        if (reason != REASON_OWN_KEPT) {
            TGHubUnseen.onSaved(account, messages); // before Telegram takes them out of its counters; saved before, too: another device was first
        }
        if (!saved.isEmpty()) {
            TGHubDeletedPreview.onSaved(account, saved.keySet(), false);
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT));
        }
    }

    /** Saves one deleted message and a copy of its media. */
    private static boolean saveDeleted(int account, long dialogId, TLRPC.Message original, int now, boolean burned, boolean kept) {
        final TLRPC.Message message = copyForSaving(account, original);
        if (message == null) {
            return false;
        }
        String mediaPath = null;
        long mediaSize = 0;
        boolean unfinished = false;
        final int kind = mediaKind(message);
        if (kind != TGHubHistoryStore.KIND_TEXT && (burned || TGHubHistorySettings.keepsMedia(account, dialogId, TGHubHistorySettings.mediaBit(kind)))) {
            // a kept self-destructing medium is the point of keeping it: its file is copied whatever "Сохранять медиа" says
            final File copy = copyMedia(account, dialogId, original, "d");
            if (copy != null) {
                mediaPath = copy.getAbsolutePath();
                mediaSize = copy.length();
            } else if (!burned) {
                unfinished = true;
            }
        }
        final int chatType = TGHubHistorySettings.chatType(account, dialogId);
        final boolean added = TGHubHistoryStore.getInstance(account).insertDeleted(dialogId, 0, chatType, now, burned, !burned, kept, message, mediaPath, kind, mediaSize);
        if (!added && mediaPath != null && !TGHubHistoryStore.getInstance(account).hasFile(mediaPath)) {
            new File(mediaPath).delete(); // not the file of the message that was saved before
        }
        final ChatState state = state(account, dialogId);
        if (burned) {
            state.burned.add(message.id);
        } else {
            state.deleted.add(message.id);
        }
        if (unfinished) {
            original.dialog_id = dialogId;
            TGHubMediaAhead.onMissing(account, original, 0);
        }
        return added;
    }

    /** The message as it is saved: without formatting or reactions if the settings say so. */
    private static TLRPC.Message copyForSaving(int account, TLRPC.Message original) {
        final TLRPC.Message message = TGHubHistoryStore.deserialize(TGHubHistoryStore.serialize(original));
        if (message == null) {
            return null;
        }
        message.dialog_id = original.dialog_id;
        message.unread = false;
        if (!TGHubHistorySettings.saveFormatting(account) && message.entities != null) {
            message.entities.clear();
        }
        if (!TGHubHistorySettings.saveReactions(account)) {
            message.reactions = null;
            message.flags &= ~1048576; // reactions
        }
        return message;
    }

    // --- the open chat ---

    /**
     * Hook in {@code ChatActivity.processDeletedMessages}: whether a deleted message of the open chat stays, with the
     * mark. Not the user's own deletions (but "Оставить у себя"). UI thread.
     */
    public static boolean keepInOpenChat(int account, long dialogId, long channelId, MessageObject message) {
        if (message == null || message.getId() <= 0 || MessageObject.isEphemeralMessageId(message.getId()) || message.scheduled
            || message.messageOwner instanceof TLRPC.TL_messageService || DialogObject.isEncryptedDialog(dialogId) || message.isSponsored()) {
            return false;
        }
        final boolean own = ownDeleting.contains(key(account, dialogId, message.getId()));
        boolean keep;
        if (own) {
            final ChatState state = peek(account, dialogId);
            keep = state != null && state.deleted.contains(message.getId());
        } else if (serverDeleting.contains(key(account, channelId, message.getId()))) {
            keep = TGHubHistorySettings.keepsDeleted(account, dialogId);
        } else {
            keep = false;
        }
        if (!keep) {
            return false;
        }
        ChatState state = peek(account, dialogId);
        if (state != null) {
            state.deleted.add(message.getId());
        }
        if (!own) {
            // The capture before Telegram's deletion saved it if cache4.db had it; if not, the message on screen is saved.
            final TLRPC.Message original = message.messageOwner;
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                if (!TGHubHistoryStore.getInstance(account).isSavedDeleted(dialogId, original.id)) {
                    original.dialog_id = dialogId;
                    if (saveDeleted(account, dialogId, original, ConnectionsManager.getInstance(account).getCurrentTime(), false, false)) {
                        TGHubUnseen.onSaved(account, java.util.Collections.singletonList(original));
                    }
                    TGHubDeletedPreview.onSaved(account, java.util.Collections.singletonList(dialogId), true);
                }
            });
        }
        return true;
    }

    // --- auto-deletion (ttl_period) ---

    /**
     * Hook in {@code MessagesController.checkDeletingTask} before the messages of an expired auto-delete timer are
     * deleted locally: they stay with the mark, as deleted ones (spec, "Чаты с таймером автоудаления"). UI thread.
     */
    public static void onAutoDeletion(int account, long dialogId, ArrayList<Integer> ids) {
        if (ids == null || ids.isEmpty() || DialogObject.isEncryptedDialog(dialogId)) {
            return;
        }
        for (Integer id : ids) {
            timerDeleting.add(key(account, dialogId, id)); // not by the user: other devices keep theirs
        }
        if (!TGHubHistorySettings.keepsDeleted(account, dialogId)) {
            return;
        }
        final ArrayList<Integer> positive = new ArrayList<>();
        for (Integer id : ids) {
            if (id != null && id > 0) {
                positive.add(id);
            }
        }
        keepOnNextDeletion(account, dialogId, positive);
    }

    // --- self-destructing media (ttl_seconds) ---

    /**
     * Whether viewing this self-destructing medium is kept to the device: the medium does not disappear and the read
     * mark ({@code readMessageContents}) is not sent, while "Сохранять удалённые" is on (spec, "Самоуничтожающиеся").
     * When it is, the medium is saved as burned. Secret chats go as in Telegram.
     */
    public static boolean holdsSecretRead(int account, MessageObject message) {
        if (message != null && !message.isOut() && DialogObject.isEncryptedDialog(message.getDialogId()) && isDeleted(message)) {
            return true; // the other side has deleted it: it is not told that this one was opened or listened to
        }
        if (message == null || message.isOut() || message.getId() <= 0 || message.scheduled || !message.isSecretMedia()) {
            return false;
        }
        final long dialogId = message.getDialogId();
        if (DialogObject.isEncryptedDialog(dialogId) || !TGHubHistorySettings.keepsDeleted(account, dialogId)) {
            return false; // kept where deleted messages are saved (chat type, bots, the chat's exception); "Сохранять медиа" does not matter
        }
        final ChatState state = peek(account, dialogId);
        if (state != null && state.viewed.contains(message.getId()) && !state.viewedElsewhere.contains(message.getId())) {
            return false; // "Отметить просмотренным" was sent: the medium goes as in Telegram on the sender's side
        }
        if (state == null || !state.burned.contains(message.getId())) {
            if (state != null) {
                state.burned.add(message.getId());
            }
            final TLRPC.Message original = message.messageOwner;
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                original.dialog_id = dialogId;
                saveDeleted(account, dialogId, original, ConnectionsManager.getInstance(account).getCurrentTime(), true, false);
                AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT));
            });
        }
        return true;
    }

    /**
     * Hook in {@code MessagesStorage.emptyMessagesMedia} (storage queue): the media to empty, kept media left out. A
     * new list: the caller's is the delete task's, which must still clear all of its rows.
     */
    public static ArrayList<Integer> keepBurnedMedia(int account, long dialogId, ArrayList<Integer> mids) {
        if (mids == null || mids.isEmpty() || DialogObject.isEncryptedDialog(dialogId)) {
            return mids;
        }
        final ChatState state = state(account, dialogId);
        if (state.burned.isEmpty()) {
            return mids;
        }
        final ArrayList<Integer> result = new ArrayList<>(mids);
        result.removeAll(state.burned);
        return result;
    }

    /**
     * Spec «просмотр и сохранение»: while deleted messages are saved for the chat, someone else's self-destructing
     * photo or video in an ordinary chat (private, group, channel) is drawn, opened ({@code PhotoViewer}) and saved
     * like any media; it is still not forwarded or shared ({@link #closesForwarding}). Not secret chats.
     */
    public static boolean opensLikeAnyMedia(MessageObject message) {
        if (message == null || message.messageOwner == null || message.messageOwner instanceof TLRPC.TL_message_secret
            || message.messageOwner.out || message.getId() <= 0 || message.scheduled) {
            return false;
        }
        final TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        if (media == null || media.ttl_seconds == 0) {
            return false;
        }
        final boolean photo = media instanceof TLRPC.TL_messageMediaPhoto && media.photo != null;
        final boolean video = media instanceof TLRPC.TL_messageMediaDocument && media.document != null
            && MessageObject.isVideoDocument(media.document) && !MessageObject.isRoundVideoDocument(media.document);
        return (photo || video) && TGHubHistorySettings.keepsDeleted(message.currentAccount, message.getDialogId());
    }

    /** Forwarding and sharing stay closed for a self-destructing medium, whatever opens it. */
    public static boolean closesForwarding(MessageObject message) {
        return opensLikeAnyMedia(message);
    }

    /** The hint of a kept self-destructing medium: it can be viewed as many times as one likes (spec), or null. */
    public static CharSequence keptMediaHint(MessageObject message) {
        if (message == null) {
            return null;
        }
        final boolean kept = message.messageOwner instanceof TLRPC.TL_message_secret
            ? !message.messageOwner.out && keepsSecret(message.currentAccount, message.getDialogId())
            : opensLikeAnyMedia(message);
        return kept ? TGHubStrings.viewAnyTimes(message.isVideo()) : null;
    }

    // --- secret chats ---

    /**
     * Secret chats (spec «Секретные чаты», as AyuGram Android): while deleted messages are saved for the chat, a
     * deletion by the other side, a self-destruct timer and the other side's clearing of the history, or deletion of
     * the whole chat, do not remove the messages here. They stay in Telegram's own storage, as they were, with the
     * mark; TGHub saves a copy of each for its marks and the chat's list of deleted messages. Nothing is sent: the
     * other side's client did its part.
     */
    public static boolean keepsSecret(int account, long dialogId) {
        return DialogObject.isEncryptedDialog(dialogId) && TGHubHistorySettings.saveDeletedAnywhere(account) && TGHubHistorySettings.keepsDeleted(account, dialogId);
    }

    /**
     * Hook in {@code MessagesStorage.markMessagesAsDeletedByRandoms} (storage queue), the other side deleted these
     * messages of a secret chat: whether they stay, saved as deleted.
     */
    public static boolean keepSecretDeletion(int account, long dialogId, ArrayList<Integer> mids) {
        if (mids == null || mids.isEmpty() || !keepsSecret(account, dialogId)) {
            return false;
        }
        saveSecret(account, dialogId, String.format(Locale.US, "SELECT uid, data, mid FROM messages_v2 WHERE uid = %d AND mid IN(%s)", dialogId, TextUtils.join(",", mids)), false);
        return true;
    }

    /**
     * Hook in {@code MessagesController.checkDeletingTask} (UI thread), a secret chat's self-destruct timer ran out:
     * the messages to delete, a new list without the kept ones (the caller's list is the task's, whose rows go).
     */
    public static ArrayList<Integer> secretTimerDeleting(int account, long dialogId, ArrayList<Integer> mids, boolean media) {
        if (mids == null || mids.isEmpty() || !keepsSecret(account, dialogId)) {
            return mids;
        }
        final ArrayList<Integer> kept = new ArrayList<>(mids);
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() ->
            saveSecret(account, dialogId, String.format(Locale.US, "SELECT uid, data, mid FROM messages_v2 WHERE uid = %d AND mid IN(%s)", dialogId, TextUtils.join(",", kept)), true));
        return new ArrayList<>();
    }

    /**
     * Hook in {@code SecretChatHelper} where the other side cleared a secret chat's history for both (UI thread):
     * whether it stays, all of it saved as deleted.
     */
    public static boolean keepSecretFlush(int account, long dialogId) {
        if (!keepsSecret(account, dialogId)) {
            return false;
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() ->
            saveSecret(account, dialogId, String.format(Locale.US, "SELECT uid, data, mid FROM messages_v2 WHERE uid = %d", dialogId), false));
        return true;
    }

    /**
     * Hook in {@code SecretChatHelper.processUpdateEncryption}, the other side deleted a whole secret chat (UI thread):
     * whether it stays, as one that has ended, with all of it saved as deleted. If there is no message in it to be
     * saved, also because the user has deleted the chat here, Telegram's own way goes on a little later.
     */
    public static boolean keepSecretEnd(int account, long dialogId) {
        if (!keepsSecret(account, dialogId)) {
            return false;
        }
        // By way of the queue of the updates: a message that came together with this one is stored first
        Utilities.stageQueue.postRunnable(() -> MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            if (saveSecret(account, dialogId, String.format(Locale.US, "SELECT uid, data, mid FROM messages_v2 WHERE uid = %d", dialogId), false) == 0) {
                AndroidUtilities.runOnUIThread(() -> MessagesController.getInstance(account).deleteDialog(dialogId, 0));
            }
        }));
        return true;
    }

    /** Hook in {@code SecretChatHelper.processPendingEncMessages} (UI thread): whether a message's deletion is not drawn. */
    public static boolean keepsSecretMessage(int account, MessageObject message) {
        return message != null && keepsSecret(account, message.getDialogId());
    }

    /**
     * Hook in {@code MessagesController.markDialogAsRead}. A secret chat is read up to a date, and the other side is told
     * it. The date of a message that it has deleted would tell that it is still here: what is sent is the date of the
     * newest unread message Telegram would still have, 0: there is none, nothing to send. Filled on the storage queue,
     * before the messages are marked read there. Null: not a secret chat.
     */
    public static int[] secretReadDate(int account, long dialogId, int maxDate) {
        if (!DialogObject.isEncryptedDialog(dialogId)) {
            return null;
        }
        final int[] date = {maxDate};
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final HashSet<Integer> deleted = new HashSet<>(state(account, dialogId).deleted);
            final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
            if (deleted.isEmpty() || database == null) {
                return;
            }
            SQLiteCursor found = null;
            try {
                final SQLiteCursor cursor = found = database.queryFinalized(String.format(Locale.US, "SELECT mid, date FROM messages_v2 WHERE uid = %d AND date <= %d AND out = 0 AND read_state IN(0,2) ORDER BY date DESC", dialogId, maxDate));
                date[0] = LiveReads.date(new LiveReads.Dates() {
                    @Override
                    public boolean next() throws Exception {
                        return cursor.next();
                    }

                    @Override
                    public int id() throws Exception {
                        return cursor.intValue(0);
                    }

                    @Override
                    public int date() throws Exception {
                        return cursor.intValue(1);
                    }
                }, deleted);
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (found != null) {
                    found.dispose();
                }
            }
        });
        return date;
    }

    /** The second half of {@link #secretReadDate}: {@code task} on the stage queue, when the date is known, if there is something to send. */
    public static void postRead(int account, int[] date, Runnable task) {
        if (date == null) {
            Utilities.stageQueue.postRunnable(task);
        } else {
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                if (date[0] > 0) {
                    Utilities.stageQueue.postRunnable(task);
                }
            });
        }
    }

    /**
     * Saves the secret chat's messages of the query as deleted (timer: burned if it has media); storage queue. Returns
     * how many messages it found, without those that only tell of an event, or -1 if they could not all be read.
     */
    private static int saveSecret(int account, long dialogId, String query, boolean timer) {
        final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
        if (database == null) {
            return -1;
        }
        int found = 0;
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        final int chatType = TGHubHistorySettings.chatType(account, dialogId);
        final ArrayList<Integer> deleted = new ArrayList<>();
        final ArrayList<Integer> burned = new ArrayList<>();
        SQLiteCursor cursor = null;
        try {
            cursor = database.queryFinalized(query);
            while (cursor.next()) {
                final NativeByteBuffer data = cursor.byteBufferValue(1);
                if (data == null) {
                    continue;
                }
                final TLRPC.Message original = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                if (original != null) {
                    original.readAttachPath(data, selfId);
                    original.dialog_id = dialogId;
                }
                data.reuse();
                if (original == null || original instanceof TLRPC.TL_messageService || original.action != null && !(original.action instanceof TLRPC.TL_messageActionEmpty)) {
                    continue;
                }
                found++;
                final TLRPC.Message message = copyForSaving(account, original);
                if (message == null) {
                    continue;
                }
                final int kind = mediaKind(message);
                final boolean isBurned = timer && kind != TGHubHistoryStore.KIND_TEXT;
                // No copy of the medium: the message keeps its own file in Telegram's storage
                TGHubHistoryStore.getInstance(account).insertDeleted(dialogId, 0, chatType, now, isBurned, true, false, message, null, kind, 0);
                if (isBurned && !message.out) {
                    TGHubHistoryStore.getInstance(account).setViewed(dialogId, message.id); // its timer started when the sender was told
                }
                (isBurned ? burned : deleted).add(message.id);
            }
        } catch (Exception e) {
            FileLog.e(e);
            found = -1;
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
        if (deleted.isEmpty() && burned.isEmpty()) {
            return found;
        }
        AndroidUtilities.runOnUIThread(() -> {
            final ChatState state = peek(account, dialogId);
            if (state != null) {
                state.deleted.addAll(deleted);
                state.deleted.addAll(burned);
                state.burned.addAll(burned);
            }
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT);
        });
        return found;
    }

    /**
     * The saved records of kept secret-chat messages went ("Удалить у себя", "Очистить удалённые", "Использование
     * памяти", retention): the messages themselves go from this phone too, as Telegram would have removed them.
     * Storage queue; nothing is sent.
     */
    static void dropSecretOriginals(int account, long dialogId, ArrayList<Integer> mids) {
        if (mids.isEmpty()) {
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.markMessagesAsDeleted(dialogId, mids, true, true, 0, 0);
        storage.updateDialogsWithDeletedMessages(dialogId, 0, mids, null);
        AndroidUtilities.runOnUIThread(() -> {
            final ChatState state = peek(account, dialogId);
            if (state != null) {
                state.deleted.removeAll(mids);
                state.burned.removeAll(mids);
            }
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.messagesDeleted, mids, 0L, false);
        });
    }

    /** Whether "Отметить просмотренным" is offered for this message. */
    public static boolean canMarkViewed(MessageObject message) {
        if (message == null || message.isOut() || message.getId() <= 0) {
            return false;
        }
        final ChatState state = peek(message.currentAccount, message.getDialogId());
        return state != null && state.burned.contains(message.getId()) && !state.viewed.contains(message.getId()) && !state.deleted.contains(message.getId());
    }

    /** "Отметить просмотренным": the read mark goes to the server as Telegram sends it; the copy stays. */
    public static void markViewed(int account, MessageObject message) {
        final long dialogId = message.getDialogId();
        final int mid = message.getId();
        final ChatState state = peek(account, dialogId);
        if (state != null) {
            state.viewed.add(mid);
            state.viewedElsewhere.remove(mid);
        }
        final int ttl = message.messageOwner.ttl == 0x7FFFFFFF ? 0 : message.messageOwner.ttl;
        MessagesController.getInstance(account).markMessageAsRead2(dialogId, mid, null, Math.max(ttl, 0), 0, false);
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubHistoryStore.getInstance(account).setViewed(dialogId, mid));
    }

    // --- mixing saved messages into the history ---

    /**
     * Hook in {@code MessagesController.processLoadedMessages} after {@code putMessages}: adds the chat's saved
     * deleted messages that fall in the loaded range. Returns the new size.
     */
    public static int mergeLoaded(int account, TLRPC.messages_Messages res, long dialogId, int mode, long threadMessageId, boolean isTopic, int count, int loadType, int fromId) {
        if (res == null || res.messages == null) {
            return 0;
        }
        final int size = res.messages.size();
        if (mode == 0 && DialogObject.isEncryptedDialog(dialogId)) {
            state(account, dialogId); // a secret chat's kept messages are still in Telegram's storage: only their marks are read
            return size;
        }
        if (mode != 0) {
            return size;
        }
        final ChatState state = state(account, dialogId);
        if (state.deleted.isEmpty()) {
            return size;
        }
        int minId = Integer.MAX_VALUE;
        int maxId = 0;
        final HashSet<Integer> contained = new HashSet<>();
        for (int a = 0; a < size; a++) {
            final TLRPC.Message message = res.messages.get(a);
            if (message.id > 0) {
                minId = Math.min(minId, message.id);
                maxId = Math.max(maxId, message.id);
                contained.add(message.id);
            }
        }
        // The range this page covers, gaps to the neighbouring pages included: older pages load below fromId, newer above it.
        if (maxId == 0) {
            // No server message on the page (the other side cleared the chat for both, a channel was cleared, the
            // oldest page is all deleted): its range is all that lies beyond where it was asked from.
            if (loadType == 0) {
                minId = 1;
                maxId = fromId > 0 ? fromId - 1 : Integer.MAX_VALUE;
            } else if (loadType == 1 && fromId > 0) {
                minId = fromId + 1;
                maxId = Integer.MAX_VALUE;
            } else {
                minId = 1;
                maxId = Integer.MAX_VALUE;
            }
        } else if (loadType == 0) {
            if (fromId > 0) {
                maxId = Math.max(maxId, fromId - 1);
            } else {
                maxId = Integer.MAX_VALUE;
            }
            if (size < count) {
                minId = 1;
            }
        } else if (loadType == 1 && fromId > 0) {
            minId = Math.min(minId, fromId + 1);
        } else if (loadType == MessagesController.LOAD_FROM_UNREAD && (threadMessageId == 0 || isTopic)) {
            minId = TGHubUnseen.from(account, res, dialogId, threadMessageId, fromId, size < count, minId);
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
        final TLRPC.TL_forumTopic topic = isTopic ? controller.getTopicsController().findTopic(-dialogId, threadMessageId) : null; // it ends before the forum does
        if (dialog != null && maxId >= dialog.top_message || topic != null && maxId >= topic.top_message) {
            maxId = Integer.MAX_VALUE;
        }
        final ArrayList<TGHubHistoryStore.Saved> saved = TGHubHistoryStore.getInstance(account).loadDeleted(dialogId, minId, maxId, 500);
        for (TGHubHistoryStore.Saved item : saved) {
            final TLRPC.Message message = item.message;
            if (contained.contains(message.id) || !belongs(account, message, threadMessageId, isTopic)) {
                continue;
            }
            prepareForShowing(account, item);
            res.messages.add(message);
            if (item.burned) {
                state.burned.add(message.id);
            }
        }
        if (res.messages.size() != size) {
            java.util.Collections.sort(res.messages, (a, b) -> {
                if (a.id > 0 && b.id > 0) {
                    return Integer.compare(b.id, a.id);
                }
                return Integer.compare(b.date, a.date);
            });
        }
        return res.messages.size();
    }

    /** The comments thread (its first message in the discussion group) a message belongs to, 0 if none. */
    private static long commentsThread(TLRPC.Message message) {
        if (message.reply_to == null) {
            return 0;
        }
        return message.reply_to.reply_to_top_id != 0 ? message.reply_to.reply_to_top_id : message.reply_to.reply_to_msg_id;
    }

    /** A saved message made ready for the chat: its media back where Telegram looks for it, or a stub. */
    /** A saved version made ready for "История изменений" (storage queue): its media back, or a stub. */
    static void prepareVersion(int account, TGHubHistoryStore.Saved item) {
        prepareForShowing(account, item);
    }

    /** "История изменений" found whether the message still has saved versions: the menu item follows. */
    static void onVersionsLeft(int account, long dialogId, int mid, boolean any) {
        final ChatState state = peek(account, dialogId);
        if (state != null) {
            if (any) {
                state.edited.add(mid);
            } else {
                state.edited.remove(mid);
            }
        }
    }

    private static void prepareForShowing(int account, TGHubHistoryStore.Saved item) {
        final TLRPC.Message message = item.message;
        message.dialog_id = item.dialogId;
        message.unread = false;
        message.media_unread = false;
        if (stubClearedMedia(item)) {
            return;
        }
        if (item.mediaPath != null) {
            if (!restoreMedia(account, message, new File(item.mediaPath), item.received) && item.received) {
                if (mediaKind(message) == TGHubHistoryStore.KIND_PHOTO && new File(item.mediaPath).exists()) {
                    putLine(message, TGHubStrings.syncPhotoInPart(), null); // the blurred preview stays
                } else {
                    putStub(message, TGHubStrings.syncFileGone(), null);
                }
            }
        } else if (mediaKind(message) != TGHubHistoryStore.KIND_TEXT && (item.received || sourceFile(account, message) == null)) {
            final TGHubSync.Absent absent = TGHubSync.absent(account, item);
            if (absent != null) {
                final TLRPC.TL_messageEntityTextUrl link = new TLRPC.TL_messageEntityTextUrl();
                link.length = absent.text.length();
                link.url = absent.address;
                putStub(message, absent.text, absent.address == null ? null : link);
            }
        }
    }

    /** Puts the stub in place of a medium cleared in "Использование памяти"; false if it was not cleared. */
    static boolean stubClearedMedia(TGHubHistoryStore.Saved item) {
        final TLRPC.Message message = item.message;
        if (item.mediaCleared) {
            putStub(message, TGHubStrings.mediaClearedStub(), null);
            return true;
        }
        return false;
    }

    /** A line in place of the message's medium, above its text. */
    private static void putStub(TLRPC.Message message, String stub, TLRPC.MessageEntity link) {
        message.media = new TLRPC.TL_messageMediaEmpty();
        putLine(message, stub, link);
    }

    /** A line above the message's text. */
    private static void putLine(TLRPC.Message message, String stub, TLRPC.MessageEntity link) {
        final boolean hadText = !TextUtils.isEmpty(message.message);
        message.message = hadText ? stub + "\n" + message.message : stub;
        final int shift = stub.length() + (hadText ? 1 : 0);
        for (TLRPC.MessageEntity entity : message.entities) {
            entity.offset += shift;
        }
        if (link != null) {
            message.entities.add(0, link);
            message.flags |= 128;
        }
    }

    // --- edits ---

    /**
     * Hook in {@code MessagesController.processUpdateArray} before the edited messages are written: the earlier
     * version of each changed message, the user's own too, is saved (storage queue task, before {@code putMessages}'s).
     */
    public static void onEdited(int account, long dialogId, ArrayList<MessageObject> edited) {
        if (edited == null || edited.isEmpty() || !TGHubHistorySettings.saveEditsAnywhere(account)) {
            return;
        }
        final ArrayList<TLRPC.Message> newer = new ArrayList<>();
        for (MessageObject object : edited) {
            final TLRPC.Message message = object.messageOwner;
            if (message == null || message.id <= 0 || message.edit_hide || object.scheduled) {
                continue;
            }
            newer.add(message);
        }
        if (newer.isEmpty()) {
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            final SQLiteDatabase database = storage.getDatabase();
            if (database == null) {
                return;
            }
            final long selfId = UserConfig.getInstance(account).getClientUserId();
            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
            boolean changed = false;
            for (TLRPC.Message message : newer) {
                final long did = message.dialog_id != 0 ? message.dialog_id : dialogId;
                if (DialogObject.isEncryptedDialog(did) || !TGHubHistorySettings.keepsEdits(account, did)) {
                    continue;
                }
                TLRPC.Message old = null;
                SQLiteCursor cursor = null;
                try {
                    cursor = database.queryFinalized(String.format(Locale.US, "SELECT data, send_state FROM messages_v2 WHERE mid = %d AND uid = %d", message.id, did));
                    if (cursor.next()) {
                        final NativeByteBuffer data = cursor.byteBufferValue(0);
                        if (data != null) {
                            old = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                            if (old != null) {
                                old.send_state = cursor.intValue(1);
                                final boolean out = old.out;
                                old.out |= old.send_state == MessageObject.MESSAGE_SEND_STATE_EDITING; // or it does not read what stands beside a post of another admin
                                old.readAttachPath(data, selfId);
                                old.out = out;
                                old = beforeOwnEdit(old);
                            }
                            data.reuse();
                        }
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                } finally {
                    if (cursor != null) {
                        cursor.dispose();
                    }
                }
                if (old == null || !contentChanged(old, message)) {
                    continue;
                }
                old.dialog_id = did;
                final TLRPC.Message version = copyForSaving(account, old);
                if (version == null) {
                    continue;
                }
                String mediaPath = null;
                long mediaSize = 0;
                boolean unfinished = false;
                final int kind = mediaKind(version);
                if (kind != TGHubHistoryStore.KIND_TEXT && !sameMedia(old.media, message.media) && TGHubHistorySettings.keepsMedia(account, did, TGHubHistorySettings.mediaBit(kind))) {
                    final File copy = copyMedia(account, did, old, "e" + now);
                    if (copy != null) {
                        mediaPath = copy.getAbsolutePath();
                        mediaSize = copy.length();
                    } else {
                        unfinished = true;
                    }
                }
                final long row = TGHubHistoryStore.getInstance(account).insertEdit(did, TGHubHistorySettings.chatType(account, did), now, version, mediaPath, kind, mediaSize);
                state(account, did).edited.add(message.id);
                if (unfinished && row > 0) {
                    TGHubMediaAhead.onMissing(account, old, row);
                }
                changed = true;
            }
            if (changed) {
                AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT));
            }
        });
    }

    /**
     * An edit made on this device is in Telegram's storage before the server has taken it, with what was there before
     * beside it ({@code SendMessagesHelper.editMessage}): the message as it was. Null: it cannot be told.
     */
    private static TLRPC.Message beforeOwnEdit(TLRPC.Message message) {
        final String previous = message.send_state == MessageObject.MESSAGE_SEND_STATE_EDITING && message.params != null ? message.params.get("prevMedia") : null;
        if (previous != null) {
            final SerializedData data = new SerializedData(Base64.decode(previous, Base64.DEFAULT));
            try {
                message.media = TLRPC.MessageMedia.TLdeserialize(data, data.readInt32(true), true);
                message.message = data.readString(true);
                message.attachPath = data.readString(true);
                message.entities = new ArrayList<>();
                for (int left = data.readInt32(true); left > 0; left--) {
                    message.entities.add(TLRPC.MessageEntity.TLdeserialize(data, data.readInt32(true), true));
                }
            } catch (RuntimeException e) {
                FileLog.e(e);
                return null;
            } finally {
                data.cleanup();
            }
            message.flags = message.entities.isEmpty() ? message.flags & ~128 : message.flags | 128;
            message.flags = message.media instanceof TLRPC.TL_messageMediaEmpty ? message.flags & ~512 : message.flags | 512;
        }
        message.send_state = MessageObject.MESSAGE_SEND_STATE_SENT;
        message.params = null;
        return message;
    }

    /** Whether the text, its formatting or the media changed (not views, reactions, buttons, polls or link previews). */
    private static boolean contentChanged(TLRPC.Message old, TLRPC.Message message) {
        if (!TextUtils.equals(old.message, message.message)) {
            return true;
        }
        if (!sameEntities(old.entities, message.entities)) {
            return true;
        }
        return !sameMedia(old.media, message.media);
    }

    private static boolean sameEntities(ArrayList<TLRPC.MessageEntity> a, ArrayList<TLRPC.MessageEntity> b) {
        final int sizeA = a == null ? 0 : a.size();
        final int sizeB = b == null ? 0 : b.size();
        if (sizeA != sizeB) {
            return false;
        }
        for (int i = 0; i < sizeA; i++) {
            final TLRPC.MessageEntity x = a.get(i);
            final TLRPC.MessageEntity y = b.get(i);
            if (x.getClass() != y.getClass() || x.offset != y.offset || x.length != y.length || !sameEntityData(x, y)) {
                return false;
            }
        }
        return true;
    }

    /** What an entity carries besides its place: as Windows and iOS compare it. */
    private static boolean sameEntityData(TLRPC.MessageEntity x, TLRPC.MessageEntity y) {
        if (!TextUtils.equals(x.url, y.url) || x.collapsed != y.collapsed) {
            return false;
        }
        if (!TextUtils.equals(x.language == null ? "" : x.language, y.language == null ? "" : y.language)) {
            return false; // the language of a code block
        }
        if (x instanceof TLRPC.TL_messageEntityMentionName) {
            return ((TLRPC.TL_messageEntityMentionName) x).user_id == ((TLRPC.TL_messageEntityMentionName) y).user_id;
        }
        if (x instanceof TLRPC.TL_messageEntityCustomEmoji) {
            return ((TLRPC.TL_messageEntityCustomEmoji) x).document_id == ((TLRPC.TL_messageEntityCustomEmoji) y).document_id;
        }
        if (x instanceof TLRPC.TL_messageEntityFormattedDate) {
            final TLRPC.TL_messageEntityFormattedDate a = (TLRPC.TL_messageEntityFormattedDate) x;
            final TLRPC.TL_messageEntityFormattedDate b = (TLRPC.TL_messageEntityFormattedDate) y;
            return a.date == b.date && a.relative == b.relative && a.short_time == b.short_time && a.long_time == b.long_time
                && a.short_date == b.short_date && a.long_date == b.long_date && a.day_of_week == b.day_of_week;
        }
        return true;
    }

    private static boolean sameMedia(TLRPC.MessageMedia a, TLRPC.MessageMedia b) {
        // A link preview comes and goes by itself
        final boolean emptyA = a == null || a instanceof TLRPC.TL_messageMediaEmpty || a instanceof TLRPC.TL_messageMediaWebPage;
        final boolean emptyB = b == null || b instanceof TLRPC.TL_messageMediaEmpty || b instanceof TLRPC.TL_messageMediaWebPage;
        if (emptyA || emptyB) {
            return emptyA == emptyB;
        }
        if (a.getClass() != b.getClass()) {
            return false;
        }
        if (a.photo != null || b.photo != null) {
            return a.photo != null && b.photo != null && a.photo.id == b.photo.id;
        }
        if (a.document != null || b.document != null) {
            return a.document != null && b.document != null && a.document.id == b.document.id;
        }
        return true; // a poll's results, a checklist's marks, a live location change by themselves: not an edit
    }

    // --- media ---

    static int mediaKind(TLRPC.Message message) {
        final TLRPC.MessageMedia media = MessageObject.getMedia(message);
        if (media instanceof TLRPC.TL_messageMediaPhoto && media.photo != null) {
            return TGHubHistoryStore.KIND_PHOTO;
        }
        if (media instanceof TLRPC.TL_messageMediaDocument && media.document != null) {
            final TLRPC.Document document = media.document;
            if (MessageObject.isStickerDocument(document) || MessageObject.isAnimatedStickerDocument(document, true)) {
                return TGHubHistoryStore.KIND_TEXT; // stickers are shared sets, Telegram gets them again
            }
            if (MessageObject.isVoiceDocument(document) || MessageObject.isRoundVideoDocument(document)) {
                return TGHubHistoryStore.KIND_VOICE;
            }
            if (MessageObject.isGifDocument(document)) {
                return TGHubHistoryStore.KIND_GIF;
            }
            if (MessageObject.isMusicDocument(document)) {
                return TGHubHistoryStore.KIND_MUSIC;
            }
            if (MessageObject.isVideoDocument(document)) {
                return TGHubHistoryStore.KIND_VIDEO;
            }
            return TGHubHistoryStore.KIND_FILE;
        }
        return TGHubHistoryStore.KIND_TEXT;
    }

    /** Where Telegram keeps the message's file, or the file it was sent from. */
    private static File sourceFile(int account, TLRPC.Message message) {
        File file = FileLoader.getInstance(account).getPathToMessage(message);
        if (file != null && file.exists() && file.length() > 0) {
            return file;
        }
        if (!TextUtils.isEmpty(message.attachPath)) {
            file = new File(message.attachPath);
            if (file.exists() && file.length() > 0) {
                return file;
            }
        }
        return null;
    }

    static boolean hasFile(int account, TLRPC.Message message) {
        return sourceFile(account, message) != null;
    }

    /**
     * The file of a message that was saved without it has come after all: it is copied now, and passed on to the user's
     * other devices. {@code row}: the saved version, 0 for a deleted message. Storage queue.
     */
    static void onFileCame(int account, TLRPC.Message message, long row) {
        final File copy = copyMedia(account, message.dialog_id, message, row == 0 ? "d" : "e" + row);
        if (copy == null) {
            return;
        }
        final TGHubHistoryStore store = TGHubHistoryStore.getInstance(account);
        if (!store.setFile(message.dialog_id, message.id, row, copy.getAbsolutePath(), copy.length())) {
            if (!store.hasFile(copy.getAbsolutePath())) {
                copy.delete(); // the message was cleared or erased meanwhile
            }
            return;
        }
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT));
    }

    private static File copyMedia(int account, long dialogId, TLRPC.Message message, String tag) {
        final File source = sourceFile(account, message);
        if (source == null) {
            return null;
        }
        final File target = new File(TGHubHistoryStore.getInstance(account).mediaDir(), dialogId + "_" + message.id + "_" + tag + "_" + source.getName());
        try {
            android.system.Os.link(source.getAbsolutePath(), target.getAbsolutePath()); // same file system: no copying
            return target;
        } catch (Exception ignored) {
        }
        try {
            if (AndroidUtilities.copyFile(source, target)) {
                return target;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        target.delete();
        return null;
    }

    /**
     * Puts the saved copy back where Telegram looks for the message's file, when the cache no longer has it. {@code
     * received}: the place is of our own making, so what lies there is ours too and follows the saved copy. Returns
     * whether there is a file to show.
     */
    private static boolean restoreMedia(int account, TLRPC.Message message, File copy, boolean received) {
        final File target = FileLoader.getInstance(account).getPathToMessage(message);
        if (target == null || target.getPath().isEmpty()) {
            return copy.exists();
        }
        if (!copy.exists()) {
            return target.exists();
        }
        final boolean photo = mediaKind(message) == TGHubHistoryStore.KIND_PHOTO;
        try {
            if (photo && TGHubPartialPhoto.is(copy)) {
                return restorePartial(copy, target, received);
            }
            if (target.exists()) {
                if (!photo || !received || target.length() == copy.length()) {
                    return true;
                }
                target.delete();
            }
            final File parent = target.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try {
                android.system.Os.link(copy.getAbsolutePath(), target.getAbsolutePath());
                return true;
            } catch (Exception ignored) {
            }
            return AndroidUtilities.copyFile(copy, target);
        } catch (Exception e) {
            FileLog.e(e);
            return target.exists();
        }
    }

    /** What there is of a photo that was passed on in part, if Android can show it. */
    private static boolean restorePartial(File copy, File target, boolean received) throws java.io.IOException {
        if (target.exists() && !received && !TGHubPartialPhoto.is(target)) {
            return true; // Telegram's own, whole
        }
        final byte[] part = TGHubPartialPhoto.read(copy);
        if (part != null && target.length() == part.length) {
            return true;
        }
        target.delete();
        if (part == null || !decodes(part)) {
            return false;
        }
        final File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        final File temporary = new File(target.getPath() + ".part");
        try (java.io.OutputStream out = new java.io.FileOutputStream(temporary)) {
            out.write(part);
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
            return false;
        }
        return true;
    }

    private static boolean decodes(byte[] picture) {
        final android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inSampleSize = 8;
        final android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
        if (bitmap == null) {
            return false;
        }
        bitmap.recycle();
        return true;
    }

    /**
     * Hook where the chat would load a message's media by itself: nothing is asked of Telegram for a saved copy, and one
     * without its file comes to rest instead of loading for ever. Any thread.
     */
    public static boolean restsWithoutFile(MessageObject message) {
        return message != null && (isDeleted(message) || TGHubCopyRequests.isUnknown(message.messageOwner));
    }

    /**
     * Hook where a message's media or its button is pressed. If the file is not there and Telegram has never had it, the
     * saved copy is put back once more, or a line says that it is gone. False: nothing special. Interface thread.
     */
    public static boolean loadsFromCopy(MessageObject message) {
        if (message == null || message.mediaExists || message.attachPathExists || !TGHubCopyRequests.isUnknown(message.messageOwner)) {
            return false;
        }
        final int account = message.currentAccount, id = message.getId();
        final long dialogId = message.getDialogId();
        final String name = message.isPhoto() ? FileLoader.getAttachFileName(FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize(true))) : message.getFileName();
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final TGHubHistoryStore.Saved item = TGHubHistoryStore.getInstance(account).getDeleted(dialogId, id);
            final boolean back = item != null && item.message != null && item.mediaPath != null && restoreMedia(account, item.message, new File(item.mediaPath), item.received);
            final File file = back ? FileLoader.getInstance(account).getPathToMessage(item.message) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (back) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.fileLoaded, name, file);
                } else {
                    android.widget.Toast.makeText(org.telegram.messenger.ApplicationLoader.applicationContext, TGHubStrings.syncFileGone(), android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        });
        return true;
    }

    // --- removing ---

    /**
     * "Удалить у себя" on a saved deleted message: gone from the saved ones, nothing goes to Telegram. {@code
     * everywhere}: from those of the user's other devices too, if TGHub Sync is connected.
     */
    public static void removeForMe(int account, long dialogId, ArrayList<Integer> ids, boolean everywhere) {
        final ChatState state = peek(account, dialogId);
        if (state != null) {
            state.deleted.removeAll(ids);
            state.burned.removeAll(ids);
            state.edited.removeAll(ids);
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            for (Integer id : ids) {
                TGHubHistoryStore.getInstance(account).removeDeleted(dialogId, id, everywhere);
            }
        });
    }

    /** After a clear in "Использование памяти" or "Очистить удалённые": the chats are read again, also the open ones. Storage queue. */
    public static void forget(int account) {
        for (Long dialogId : new ArrayList<>(states(account).keySet())) {
            states(account).put(dialogId, read(account, dialogId));
        }
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT));
    }

    /**
     * TGHub Sync has changed what is saved of this chat; {@code gone} are not shown any more: they leave the open chat,
     * if they were in it as saved copies. The open chat asks for what has come ({@link #loadCame}).
     */
    static void onSynced(int account, long dialogId, ArrayList<Integer> gone) {
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ChatState before = peek(account, dialogId);
            final ArrayList<Integer> came = new ArrayList<>();
            if (before != null) {
                final ChatState now = read(account, dialogId);
                states(account).put(dialogId, now); // the open chat asks for it without the database
                gone.retainAll(before.deleted);
                came.addAll(now.deleted);
                came.removeAll(before.deleted);
            } else {
                gone.clear();
            }
            TGHubDeletedPreview.onSynced(account, dialogId);
            TGHubUnseen.onCame(account, dialogId);
            AndroidUtilities.runOnUIThread(() -> {
                if (!gone.isEmpty()) {
                    final TLRPC.Chat chat = dialogId < 0 ? MessagesController.getInstance(account).getChat(-dialogId) : null;
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.messagesDeleted, gone, ChatObject.isChannel(chat) ? chat.id : 0L, false);
                }
                if (!came.isEmpty()) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.tghubSavedCame, dialogId, came);
                }
                if (before != null) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_MESSAGE_TEXT);
                }
            });
        });
    }

    /** What one batch from the other devices may add to the open chat at once; the rest is there when it is opened next. */
    private static final int MOST_CAME = OpenCopies.MOST;

    /**
     * Saved deleted messages for a chat that is open already, newest first, those of its topic or comments only (as
     * {@link #mergeLoaded} takes them). UI thread, also {@code done}.
     */
    public static void loadCame(int account, long dialogId, ArrayList<Integer> ids, long threadMessageId, boolean isTopic, Utilities.Callback<ArrayList<MessageObject>> done) {
        java.util.Collections.sort(ids, java.util.Collections.reverseOrder());
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<TLRPC.Message> found = new ArrayList<>();
            final ArrayList<Long> userIds = new ArrayList<>(), chatIds = new ArrayList<>();
            final ArrayList<TLRPC.User> users = new ArrayList<>();
            final ArrayList<TLRPC.Chat> chats = new ArrayList<>();
            for (int id : ids.subList(0, Math.min(ids.size(), MOST_CAME))) {
                try {
                    final TGHubHistoryStore.Saved item = state(account, dialogId).deleted.contains(id) ? TGHubHistoryStore.getInstance(account).getDeleted(dialogId, id) : null;
                    if (item == null || item.message == null || !belongs(account, item.message, threadMessageId, isTopic)) {
                        continue;
                    }
                    prepareForShowing(account, item);
                    MessagesStorage.addUsersAndChatsFromMessage(item.message, userIds, chatIds, null);
                    found.add(item.message);
                } catch (Exception e) {
                    FileLog.e(e); // the open chat waits for the answer
                }
            }
            try {
                if (!userIds.isEmpty()) {
                    MessagesStorage.getInstance(account).getUsersInternal(userIds, users);
                }
                if (!chatIds.isEmpty()) {
                    MessagesStorage.getInstance(account).getChatsInternal(TextUtils.join(",", chatIds), chats);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                MessagesController.getInstance(account).putUsers(users, true);
                MessagesController.getInstance(account).putChats(chats, true);
                final ArrayList<MessageObject> objects = new ArrayList<>();
                for (TLRPC.Message message : found) {
                    objects.add(new MessageObject(account, message, true, true));
                }
                done.run(objects);
            });
        });
    }

    /** Whether a message is shown in this topic, or in these comments; every one is in the whole chat ({@code threadMessageId} 0). */
    private static boolean belongs(int account, TLRPC.Message message, long threadMessageId, boolean isTopic) {
        return threadMessageId == 0 || (isTopic ? MessageObject.getTopicId(account, message, true) : commentsThread(message)) == threadMessageId;
    }

    /** The file of a saved deleted message has come, or its loading has begun or failed: the open chat shows it anew. */
    static void redraw(int account, long dialogId, int mid) {
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final TGHubHistoryStore.Saved item = TGHubHistoryStore.getInstance(account).getDeleted(dialogId, mid);
            if (item == null || item.message == null || peek(account, dialogId) == null) {
                return;
            }
            prepareForShowing(account, item);
            AndroidUtilities.runOnUIThread(() -> {
                final ArrayList<MessageObject> objects = new ArrayList<>();
                objects.add(new MessageObject(account, item.message, true, true));
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.replaceMessagesObjects, dialogId, objects);
            });
        });
    }

    /** The account logs out or a new one logs in to its slot ({@code MessagesStorage.cleanup}, storage queue). */
    public static void wipe(int account) {
        TGHubSync.onWipe(account); // its engine writes into the same database
        states(account).clear();
        TGHubHistoryStore.getInstance(account).wipe();
        TGHubDeletedPreview.forget(account);
        TGHubUnseen.forget(account);
        TGHubChatExceptions.forget(account); // the chat exceptions live in the same database
        TGHubReadDates.forget(account);
        TGHubLastSeen.forget(account);
        TGHubRegistration.forget(account);
    }

    // --- retention ---

    private static final long[] lastRetentionCheck = new long[UserConfig.MAX_ACCOUNT_COUNT];

    /** Hook when the account's database opens (storage queue): what other devices have saved is fetched at once. */
    public static void onStorageOpened(int account) {
        TGHubChatExceptions.preload(account);
        TGHubSync.onStorageOpened(account); // first: it may take back what an earlier build had counted as unseen
        TGHubUnseen.load(account); // the chats list and the folders count with it from the start
    }

    /** The same a little later, when the application has started: the retention check, at start and once a day. */
    public static void onStorageSettled(int account) {
        TGHubSeen.preload(account);
        TGHubReadDates.preload(account);
        TGHubLastSeen.preload(account);
        TGHubRegistration.preload(account);
        checkRetention(account);
    }

    /** The retention was changed on the settings screen: checked at once (storage queue). */
    public static void checkRetentionNow(int account) {
        lastRetentionCheck[account] = 0;
        checkRetention(account);
    }

    public static void checkRetention(int account) {
        final long now = System.currentTimeMillis();
        if (now - lastRetentionCheck[account] < 60 * 60 * 1000L) {
            scheduleRetention(account);
            return;
        }
        lastRetentionCheck[account] = now;
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return;
        }
        final int time = (int) (now / 1000);
        int removed = 0;
        for (int chatType = TGHubHistorySettings.CHAT_PRIVATE; chatType <= TGHubHistorySettings.CHAT_CHANNEL; chatType++) {
            final int days = TGHubHistorySettings.retentionDays(account, chatType);
            if (days > 0) {
                removed += TGHubHistoryStore.getInstance(account).removeOlder(chatType, time - days * 86400);
            }
        }
        if (removed > 0) {
            forget(account);
        }
        scheduleRetention(account);
    }

    private static final Runnable[] retentionRunnables = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];

    private static void scheduleRetention(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            Runnable runnable = retentionRunnables[account];
            if (runnable == null) {
                retentionRunnables[account] = runnable = () -> MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> checkRetention(account));
            }
            AndroidUtilities.cancelRunOnUIThread(runnable);
            AndroidUtilities.runOnUIThread(runnable, 24 * 60 * 60 * 1000L);
        });
    }
}
