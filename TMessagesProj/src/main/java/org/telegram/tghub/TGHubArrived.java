package org.telegram.tghub;

import android.os.SystemClock;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_update;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * Messages that came but are not in Telegram's database. Telegram drops an update that does not fit in its order (one
 * is missing before it, or the answer to "what was missed" is on its way) and asks the server instead; when the message
 * was deleted within these seconds, the answer has only the deletion, and nothing would be left to save. So what comes
 * is remembered here until it is written, and which deleted messages were not found, for content that comes after its
 * deletion. In memory only, for a short time; how Telegram keeps its state is not changed.
 */
public final class TGHubArrived {

    private static final long KEEP = 30 * 60_000;
    private static final int MESSAGES = 500, DELETED = 3000;

    private static final TGHubArrived[] instances = new TGHubArrived[UserConfig.MAX_ACCOUNT_COUNT];

    static {
        for (int account = 0; account < instances.length; account++) {
            instances[account] = new TGHubArrived();
        }
    }

    private static final class Came {
        final TLRPC.Message message;
        final long time;

        Came(TLRPC.Message message, long time) {
            this.message = message;
            this.time = time;
        }
    }

    /** Whose messages these are: another user may log in in this place. */
    private long user;
    private final LinkedHashMap<String, Came> came = new LinkedHashMap<>();
    /** The deleted messages that nobody knew, and since when. */
    private final LinkedHashMap<String, Long> deleted = new LinkedHashMap<>();

    TGHubArrived() {
    }

    // --- hooks ---

    /** Hook in {@code MessagesController.processUpdates}, before Telegram decides what fits. Its queue. */
    public static void onUpdates(int account, TLRPC.Updates updates) {
        try {
            if (!TGHubHistorySettings.saveDeletedAnywhere(account)) {
                return;
            }
            final ArrayList<TLRPC.Message> messages = messages(updates, UserConfig.getInstance(account).getClientUserId());
            if (!messages.isEmpty()) {
                saveLate(account, of(account).onCame(messages, SystemClock.elapsedRealtime()));
            }
            of(account).onEdited(edited(updates));
        } catch (RuntimeException e) {
            FileLog.e(e); // the messages themselves are more important
        }
    }

    /** Hook in {@code MessagesStorage.putMessagesInternal}: from now on the database has them. Storage queue. */
    public static void onWritten(int account, List<TLRPC.Message> messages) {
        try {
            if (messages != null && !messages.isEmpty() && TGHubHistorySettings.saveDeletedAnywhere(account)) {
                saveLate(account, of(account).onWritten(messages, SystemClock.elapsedRealtime()));
            }
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    private static void saveLate(int account, ArrayList<TLRPC.Message> late) {
        if (!late.isEmpty()) {
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubHistory.saveLate(account, late));
        }
    }

    /**
     * The messages of a deletion that the database does not have: those that came are returned, the others remembered.
     * {@code dialogId} as in the deletion: 0 for private chats and basic groups.
     */
    static ArrayList<TLRPC.Message> onDeleted(int account, long dialogId, List<Integer> ids, Set<Integer> known) {
        return of(account).onDeleted(dialogId, ids, known, SystemClock.elapsedRealtime());
    }

    /** What the user deletes here is not saved from memory. {@code dialogId} is the chat itself. */
    static void onOwnDeletion(int account, long dialogId, List<Integer> ids) {
        of(account).forget(dialogId, ids);
    }

    private static TGHubArrived of(int account) {
        final TGHubArrived arrived = instances[account];
        final long user = UserConfig.getInstance(account).getClientUserId();
        synchronized (arrived) {
            if (arrived.user != user) {
                arrived.user = user;
                arrived.came.clear();
                arrived.deleted.clear();
            }
        }
        return arrived;
    }

    // --- what is remembered ---

    /** Returns those that are already deleted. */
    synchronized ArrayList<TLRPC.Message> onCame(List<TLRPC.Message> messages, long now) {
        final ArrayList<TLRPC.Message> late = new ArrayList<>();
        forgetOld(now);
        for (TLRPC.Message message : messages) {
            final String key = key(message);
            if (deleted.remove(key) != null) {
                late.add(message);
            } else {
                came.remove(key); // to the end
                came.put(key, new Came(message, now));
            }
        }
        forgetOld(now);
        return late;
    }

    /** A message that waits here was edited: its last version counts. */
    synchronized void onEdited(List<TLRPC.Message> messages) {
        for (TLRPC.Message message : messages) {
            final String key = key(message);
            final Came before = came.get(key);
            if (before != null) {
                came.put(key, new Came(message, before.time));
            }
        }
    }

    /** Returns those that are already deleted. */
    synchronized ArrayList<TLRPC.Message> onWritten(List<TLRPC.Message> messages, long now) {
        final ArrayList<TLRPC.Message> late = new ArrayList<>();
        if (came.isEmpty() && deleted.isEmpty()) {
            return late;
        }
        forgetOld(now);
        for (TLRPC.Message message : messages) {
            if (isWanted(message)) {
                final String key = key(message);
                came.remove(key);
                if (deleted.remove(key) != null) {
                    late.add(message);
                }
            }
        }
        return late;
    }

    synchronized ArrayList<TLRPC.Message> onDeleted(long dialogId, List<Integer> ids, Set<Integer> known, long now) {
        final ArrayList<TLRPC.Message> found = new ArrayList<>();
        forgetOld(now);
        for (Integer id : ids) {
            final String key = dialogId + "_" + id;
            final Came message = came.remove(key);
            if (known.contains(id)) {
                continue;
            }
            if (message != null) {
                found.add(message.message);
            } else {
                deleted.remove(key);
                deleted.put(key, now);
            }
        }
        forgetOld(now);
        return found;
    }

    synchronized void forget(long dialogId, List<Integer> ids) {
        for (Integer id : ids) {
            for (String key : new String[]{dialogId + "_" + id, "0_" + id}) {
                final Came message = came.get(key);
                if (message != null && MessageObject.getDialogId(message.message) == dialogId) {
                    came.remove(key);
                }
            }
        }
    }

    private void forgetOld(long now) {
        for (Iterator<Came> each = came.values().iterator(); each.hasNext(); ) {
            if (now - each.next().time <= KEEP && came.size() <= MESSAGES) {
                break;
            }
            each.remove();
        }
        for (Iterator<Long> each = deleted.values().iterator(); each.hasNext(); ) {
            if (now - each.next() <= KEEP && deleted.size() <= DELETED) {
                break;
            }
            each.remove();
        }
    }

    // --- what comes ---

    private static boolean isWanted(TLRPC.Message message) {
        return message != null && message.id > 0 && message.peer_id != null && !(message instanceof TLRPC.TL_messageEmpty) && !(message instanceof TLRPC.TL_messageService)
            && !MessageObject.isEphemeralMessageId(message.id) && !DialogObject.isEncryptedDialog(message.dialog_id);
    }

    /** As deletions name them: private chats and basic groups together, each channel for itself. */
    private static String key(TLRPC.Message message) {
        return (message.peer_id.channel_id != 0 ? -message.peer_id.channel_id : 0) + "_" + message.id;
    }

    static ArrayList<TLRPC.Message> messages(TLRPC.Updates updates, long selfId) {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        if (updates instanceof TLRPC.TL_updateShortMessage || updates instanceof TLRPC.TL_updateShortChatMessage) {
            messages.add(fromShort(updates, selfId));
        } else if (updates instanceof TLRPC.TL_updates || updates instanceof TLRPC.TL_updatesCombined) {
            for (TLRPC.Update update : updates.updates) {
                add(messages, update);
            }
        } else if (updates instanceof TLRPC.TL_updateShort) {
            add(messages, updates.update);
        }
        return wanted(messages);
    }

    static ArrayList<TLRPC.Message> edited(TLRPC.Updates updates) {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        if (updates instanceof TLRPC.TL_updates || updates instanceof TLRPC.TL_updatesCombined) {
            for (TLRPC.Update update : updates.updates) {
                if (update instanceof TL_update.TL_updateEditMessage) {
                    messages.add(((TL_update.TL_updateEditMessage) update).message);
                } else if (update instanceof TL_update.TL_updateEditChannelMessage) {
                    messages.add(((TL_update.TL_updateEditChannelMessage) update).message);
                }
            }
        }
        return wanted(messages);
    }

    private static ArrayList<TLRPC.Message> wanted(ArrayList<TLRPC.Message> messages) {
        for (Iterator<TLRPC.Message> each = messages.iterator(); each.hasNext(); ) {
            if (!isWanted(each.next())) {
                each.remove();
            }
        }
        return messages;
    }

    private static void add(ArrayList<TLRPC.Message> messages, TLRPC.Update update) {
        if (update instanceof TL_update.TL_updateNewMessage) {
            messages.add(((TL_update.TL_updateNewMessage) update).message);
        } else if (update instanceof TL_update.TL_updateNewChannelMessage) {
            messages.add(((TL_update.TL_updateNewChannelMessage) update).message);
        }
    }

    /** The message of a short update, as {@code MessagesController.processUpdates} makes it. */
    private static TLRPC.Message fromShort(TLRPC.Updates updates, long selfId) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = updates.id;
        message.from_id = new TLRPC.TL_peerUser();
        if (updates instanceof TLRPC.TL_updateShortMessage) {
            message.from_id.user_id = updates.out ? selfId : updates.user_id;
            message.peer_id = new TLRPC.TL_peerUser();
            message.peer_id.user_id = updates.user_id;
            message.dialog_id = updates.user_id;
        } else {
            message.from_id.user_id = updates.from_id;
            message.peer_id = new TLRPC.TL_peerChat();
            message.peer_id.chat_id = updates.chat_id;
            message.dialog_id = -updates.chat_id;
        }
        message.fwd_from = updates.fwd_from;
        message.silent = updates.silent;
        message.out = updates.out;
        message.mentioned = updates.mentioned;
        message.media_unread = updates.media_unread;
        message.entities = updates.entities;
        message.message = updates.message;
        message.date = updates.date;
        message.via_bot_id = updates.via_bot_id;
        message.flags = updates.flags | TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        message.reply_to = updates.reply_to;
        message.ttl_period = updates.ttl_period;
        message.media = new TLRPC.TL_messageMediaEmpty();
        return message;
    }
}
