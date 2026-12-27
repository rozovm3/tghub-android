package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TGHub: a chat whose last message was deleted keeps showing the saved copy in the chat list, with its text and time,
 * until a newer message comes (spec docs/spec/message-history.md, «Строка чата в списке»).
 *
 * <p>Only what the row shows and where it stands: Telegram's own last message, its date, the unread counters and the
 * read state stay as they are. The newest saved copy of each chat (and of each topic of a forum) is read from
 * {@link TGHubHistoryStore} on the storage queue and kept here; the maps change on the UI thread only, so the list is
 * never sorted by two different answers. Secret chats need none of it: their kept messages are still Telegram's.
 */
public final class TGHubDeletedPreview {

    private static final int TOPICS_DEPTH = 300; // how many of a forum's newest copies are looked through for its topics

    private TGHubDeletedPreview() {
    }

    /** The newest saved copy of a chat or topic; of an album, all of its saved parts, newest first. */
    private static final class Copy {
        final int mid;
        final int date;
        final long groupedId;
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        ArrayList<MessageObject> objects;

        Copy(TLRPC.Message message) {
            mid = message.id;
            date = message.date;
            groupedId = message.grouped_id;
            messages.add(message);
        }

        /** Whether it is newer than the last message Telegram has (negative: one being sent, 0: none). */
        boolean isNewerThan(int topMessage, int topDate) {
            return topMessage > 0 ? mid > topMessage : topMessage == 0 || date > topDate;
        }
    }

    private static final class State {
        final ConcurrentHashMap<Long, Copy> chats = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, HashMap<Long, Copy>> topics = new ConcurrentHashMap<>();
        boolean loaded; // storage queue
        final HashSet<Long> pending = new HashSet<>(); // synchronized on itself; 0: all chats
    }

    private static final State[] states = new State[UserConfig.MAX_ACCOUNT_COUNT];

    private static State state(int account) {
        State state = states[account];
        if (state == null) {
            synchronized (TGHubDeletedPreview.class) {
                state = states[account];
                if (state == null) {
                    states[account] = state = new State();
                }
            }
        }
        return state;
    }

    // --- what the chat list asks (UI thread) ---

    private static Copy shown(int account, TLRPC.Dialog dialog) {
        if (dialog == null || dialog instanceof TLRPC.TL_dialogFolder || dialog instanceof TLRPC.TL_dialogCommunity) {
            return null;
        }
        final Copy copy = state(account).chats.get(dialog.id);
        if (copy == null || !copy.isNewerThan(dialog.top_message, dialog.last_message_date)) {
            return null;
        }
        if (copy.groupedId != 0) {
            final ArrayList<MessageObject> real = MessagesController.getInstance(account).dialogMessage.get(dialog.id);
            if (real != null && !real.isEmpty() && real.get(0) != null && real.get(0).messageOwner.grouped_id == copy.groupedId) {
                return null; // only a part of the album was deleted: the row shows what is left of it
            }
        }
        return copy;
    }

    /** The messages the chat's row shows: the saved copy if it is the newest, else Telegram's last message. */
    public static ArrayList<MessageObject> messages(int account, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(account);
        final Copy copy = shown(account, controller.dialogs_dict.get(dialogId));
        if (copy == null) {
            return controller.dialogMessage.get(dialogId);
        }
        if (copy.objects == null) {
            final ArrayList<MessageObject> objects = new ArrayList<>();
            for (TLRPC.Message message : copy.messages) {
                objects.add(new MessageObject(account, message, false, false));
            }
            copy.objects = objects;
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubHistory.know(account, dialogId));
        }
        return copy.objects;
    }

    /** The time the chat's row shows and stands by; {@code date} is Telegram's (or the draft's). */
    public static long date(int account, TLRPC.Dialog dialog, long date) {
        final Copy copy = shown(account, dialog);
        return copy == null ? date : Math.max(date, copy.date);
    }

    /** Whether the chat stays in the list although no message is left in it: its row shows a saved copy. */
    public static boolean keepsRow(int account, long dialogId) {
        return state(account).chats.containsKey(dialogId);
    }

    private static Copy shown(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        final HashMap<Long, Copy> topics = state(account).topics.get(dialogId);
        final Copy copy = topics == null ? null : topics.get(TGHubSeen.topicId(account, dialogId, topic));
        return copy != null && copy.isNewerThan(topic.top_message, topic.topMessage != null ? topic.topMessage.date : 0) ? copy : null;
    }

    /** The message a forum topic's row shows. */
    public static TLRPC.Message topicMessage(int account, long dialogId, TLRPC.TL_forumTopic topic) {
        final Copy copy = topic.topMessage == null ? null : shown(account, dialogId, topic);
        return copy == null ? topic.topMessage : copy.messages.get(0);
    }

    /** The album of the message a forum topic's row shows: Telegram's belongs to its own last message only. */
    public static ArrayList<MessageObject> topicAlbum(TLRPC.TL_forumTopic topic, MessageObject message) {
        return message != null && topic.topMessage != null && message.getId() > 0 && message.getId() > topic.topMessage.id ? null : topic.groupedMessages;
    }

    // --- reading the copies ---

    /** Hook before the chat list loads from the database (storage queue): all chats, once. */
    public static void load(int account) {
        final State state = state(account);
        if (state.loaded || UserConfig.getInstance(account).getClientUserId() == 0) {
            return;
        }
        state.loaded = true;
        read(account, TGHubHistoryStore.getInstance(account).chatsWithDeleted(), false);
    }

    /** Hook before a forum's topics load from the database (storage queue). */
    public static void loadTopics(int account, long dialogId) {
        read(account, Collections.singletonList(dialogId), false);
    }

    /**
     * Copies of these chats were just saved (storage queue). Before Telegram's own deletion ({@code refresh} false)
     * the list is left to Telegram, which updates it right after.
     */
    static void onSaved(int account, Collection<Long> dialogIds, boolean refresh) {
        read(account, dialogIds, refresh);
    }

    /** Copies of the chat (0: of any chat) were removed or cleared: its row follows. Any thread. */
    static void onRemoved(int account, long dialogId) {
        final State state = state(account);
        synchronized (state.pending) {
            final boolean scheduled = !state.pending.isEmpty();
            state.pending.add(dialogId);
            if (scheduled) {
                return;
            }
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final HashSet<Long> dialogIds;
            synchronized (state.pending) {
                dialogIds = new HashSet<>(state.pending);
                state.pending.clear();
            }
            for (long changed : dialogIds) {
                TGHubUnseen.onChanged(account, changed);
            }
            if (dialogIds.remove(0L)) {
                dialogIds.addAll(state.chats.keySet());
                dialogIds.addAll(state.topics.keySet());
            }
            read(account, dialogIds, true);
        });
    }

    /**
     * Hook in {@code MessagesController.deleteDialog}, the user cleared the chat's history or deleted the chat: the
     * copies stay saved, but those there are now are not shown in the list any more. UI thread.
     */
    public static void onOwnClear(int account, long dialogId) {
        TGHubSync.onOwnClear(account, dialogId);
        final State state = state(account);
        state.chats.remove(dialogId);
        state.topics.remove(dialogId);
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            TGHubHistoryStore.getInstance(account).hidePreview(dialogId);
            TGHubUnseen.onOwnClear(account, dialogId);
            read(account, Collections.singletonList(dialogId), true); // a copy saved in between
        });
    }

    /** TGHub Sync has changed what is saved of this chat (storage queue). */
    static void onSynced(int account, long dialogId) {
        read(account, Collections.singletonList(dialogId), true);
    }

    /** The account logged out, its copies are gone (storage queue). */
    static void forget(int account) {
        final State state = state(account);
        state.loaded = false;
        AndroidUtilities.runOnUIThread(() -> {
            state.chats.clear();
            state.topics.clear();
        });
    }

    private static void read(int account, Collection<Long> dialogIds, boolean refresh) {
        final HashMap<Long, Copy> chats = new HashMap<>();
        final HashMap<Long, HashMap<Long, Copy>> topics = new HashMap<>();
        final ArrayList<Long> read = new ArrayList<>();
        final ArrayList<Long> usersToLoad = new ArrayList<>();
        final ArrayList<Long> chatsToLoad = new ArrayList<>();
        final TGHubHistoryStore store = TGHubHistoryStore.getInstance(account);
        for (long dialogId : dialogIds) {
            if (dialogId == 0 || DialogObject.isEncryptedDialog(dialogId)) {
                continue;
            }
            read.add(dialogId);
            final Copy copy = newest(store, dialogId);
            if (copy != null) {
                chats.put(dialogId, copy);
                addPeers(copy, usersToLoad, chatsToLoad);
                final HashMap<Long, Copy> ofTopics = newestOfTopics(account, store, dialogId);
                if (ofTopics != null) {
                    topics.put(dialogId, ofTopics);
                    for (Copy ofTopic : ofTopics.values()) {
                        addPeers(ofTopic, usersToLoad, chatsToLoad);
                    }
                }
            }
        }
        if (read.isEmpty()) {
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        final ArrayList<TLRPC.User> users = usersToLoad.isEmpty() ? new ArrayList<>() : storage.getUsers(usersToLoad);
        final ArrayList<TLRPC.Chat> senders = chatsToLoad.isEmpty() ? new ArrayList<>() : storage.getChats(chatsToLoad);
        AndroidUtilities.runOnUIThread(() -> {
            final MessagesController controller = MessagesController.getInstance(account);
            controller.putUsers(users, true);
            controller.putChats(senders, true);
            final State state = state(account);
            for (long dialogId : read) {
                final Copy copy = chats.get(dialogId);
                if (copy != null) {
                    state.chats.put(dialogId, copy);
                } else {
                    state.chats.remove(dialogId);
                }
                final HashMap<Long, Copy> ofTopics = topics.get(dialogId);
                if (ofTopics != null) {
                    state.topics.put(dialogId, ofTopics);
                } else {
                    state.topics.remove(dialogId);
                }
            }
            if (refresh) {
                controller.sortDialogs(null);
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
                for (long dialogId : read) {
                    if (isForum(account, dialogId)) {
                        controller.getTopicsController().sortTopics(-dialogId, true);
                    }
                }
            }
        });
    }

    private static Copy newest(TGHubHistoryStore store, long dialogId) {
        ArrayList<TGHubHistoryStore.Saved> saved = store.listForPreview(dialogId, 1);
        if (saved.isEmpty()) {
            return null;
        }
        final Copy copy = copyOf(saved.get(0));
        if (copy.groupedId != 0) {
            saved = store.listForPreview(dialogId, 10);
            for (TGHubHistoryStore.Saved item : saved) {
                if (item.mid != copy.mid && item.message.grouped_id == copy.groupedId) {
                    TGHubHistory.stubClearedMedia(item);
                    copy.messages.add(item.message);
                }
            }
        }
        return copy;
    }

    private static HashMap<Long, Copy> newestOfTopics(int account, TGHubHistoryStore store, long dialogId) {
        if (!isForum(account, dialogId)) {
            return null;
        }
        final int type = MessagesController.getInstance(account).isMonoForum(dialogId) ? MessagesStorage.FORUM_TYPE_DIRECT : MessagesStorage.FORUM_TYPE_CHAT;
        final HashMap<Long, Copy> result = new HashMap<>();
        for (TGHubHistoryStore.Saved item : store.listForPreview(dialogId, TOPICS_DEPTH)) {
            final long topicId = MessageObject.getTopicId(account, item.message, type);
            if (!result.containsKey(topicId)) {
                result.put(topicId, copyOf(item));
            }
        }
        return result;
    }

    private static Copy copyOf(TGHubHistoryStore.Saved item) {
        TGHubHistory.stubClearedMedia(item);
        return new Copy(item.message);
    }

    private static boolean isForum(int account, long dialogId) {
        return dialogId < 0 && (ChatObject.isForum(account, dialogId) || MessagesController.getInstance(account).isMonoForum(dialogId));
    }

    private static void addPeers(Copy copy, ArrayList<Long> users, ArrayList<Long> chats) {
        try {
            MessagesStorage.addUsersAndChatsFromMessage(copy.messages.get(0), users, chats, null);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
