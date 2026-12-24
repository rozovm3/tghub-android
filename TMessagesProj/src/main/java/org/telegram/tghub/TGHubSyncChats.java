package org.telegram.tghub;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tghub.sync.Records;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What TGHub Sync has to know of a chat for certain: whether it is a channel or a basic group, and whether it is
 * protected. A chat that is not in memory proves neither, so it is read from Telegram's database. Any thread.
 */
final class TGHubSyncChats {

    private final int account;
    /** From the database: chats, and what is known of users in full. */
    private final ConcurrentHashMap<Long, TLObject> found = new ConcurrentHashMap<>();
    private final Set<Long> missing = ConcurrentHashMap.newKeySet();
    private final Set<Long> looking = ConcurrentHashMap.newKeySet();

    TGHubSyncChats(int account) {
        this.account = account;
    }

    private TLRPC.Chat chat(long dialogId) {
        final TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        return chat != null ? chat : (TLRPC.Chat) found.get(dialogId);
    }

    /** Null: not known, or not yet. */
    Records.Peer peer(long dialogId) {
        if (dialogId > 0) {
            return new Records.Peer(Records.USER, dialogId);
        }
        final TLRPC.Chat chat = chat(dialogId);
        return chat == null ? null : new Records.Peer(ChatObject.isChannel(chat) ? Records.CHANNEL : Records.GROUP, -dialogId);
    }

    /** Whether nothing may be forwarded from the chat; also if that cannot be found out. Null: not known yet, see {@link #find}. */
    Boolean isProtected(long dialogId) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (dialogId < 0) {
            final TLRPC.Chat chat = chat(dialogId);
            if (chat != null) {
                return controller.isChatNoForwards(chat);
            }
        } else {
            TLRPC.UserFull user = controller.getUserFull(dialogId);
            if (user == null) {
                user = (TLRPC.UserFull) found.get(dialogId);
            }
            if (user != null) {
                return controller.isUserNoForwards(user);
            }
        }
        return missing.contains(dialogId) ? Boolean.TRUE : null;
    }

    /** Looks for these in Telegram's database; {@code then} runs on the storage queue. */
    void find(Collection<Long> dialogs, Runnable then) {
        final java.util.ArrayList<Long> now = new java.util.ArrayList<>();
        for (Long dialogId : dialogs) {
            if (looking.add(dialogId)) {
                now.add(dialogId);
            }
        }
        if (now.isEmpty()) {
            return;
        }
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            for (Long dialogId : now) {
                TLObject what = null;
                try {
                    what = dialogId < 0 ? MessagesStorage.getInstance(account).getChat(-dialogId) : user(dialogId);
                } catch (Exception e) {
                    FileLog.e(e);
                }
                if (what != null) {
                    found.put(dialogId, what);
                    missing.remove(dialogId);
                } else {
                    missing.add(dialogId);
                }
                looking.remove(dialogId);
            }
            then.run();
        });
    }

    private TLRPC.UserFull user(long id) throws Exception {
        final SQLiteDatabase database = MessagesStorage.getInstance(account).getDatabase();
        if (database == null) {
            return null;
        }
        final SQLiteCursor cursor = database.queryFinalized("SELECT info FROM user_settings WHERE uid = " + id);
        try {
            final NativeByteBuffer data = cursor.next() ? cursor.byteBufferValue(0) : null;
            if (data == null) {
                return null;
            }
            try {
                return TLRPC.UserFull.TLdeserialize(data, data.readInt32(false), false);
            } finally {
                data.reuse();
            }
        } finally {
            cursor.dispose();
        }
    }
}
