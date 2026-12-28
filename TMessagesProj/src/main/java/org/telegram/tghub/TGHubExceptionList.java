package org.telegram.tghub;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The chats that have exceptions, for the list of them (spec docs/spec/chat-exceptions.md, "Список исключений"), and what
 * a reset of some of them means. Names come from memory or Telegram's database on this device: nobody is asked for them.
 */
final class TGHubExceptionList {

    /** For a filter and for a reset: all kinds. */
    static final int ALL = -1;
    private static final int KINDS = TGHubChatExceptions.KIND_TYPING + 1;

    private TGHubExceptionList() {
    }

    static final class Row {
        final long dialogId;
        final int[] values;
        /** The person or the chat; of a secret chat the person. Null: not known on this device. */
        final TLObject peer;
        final boolean secret;

        Row(long dialogId, int[] values, TLObject peer) {
            this.dialogId = dialogId;
            this.values = values;
            this.peer = peer;
            secret = DialogObject.isEncryptedDialog(dialogId);
        }

        /** Null: not known. */
        String name() {
            return peer instanceof TLRPC.User ? UserObject.getUserName((TLRPC.User) peer) : peer instanceof TLRPC.Chat ? ((TLRPC.Chat) peer).title : null;
        }

        boolean has(int kind) {
            return kind != ALL ? values[kind] != TGHubChatExceptions.DEFAULT : has(0) || has(1) || has(2);
        }

        /** Whether the chat's menu has this kind; of an unknown chat all, and always one that is set. */
        boolean offers(int kind) {
            return has(kind) || kind != TGHubChatExceptions.KIND_TYPING || !(peer instanceof TLRPC.Chat) || canType((TLRPC.Chat) peer);
        }

        /** "Не сохранять · Никогда не читать". */
        String summary() {
            final StringBuilder all = new StringBuilder();
            for (int kind = 0; kind < KINDS; kind++) {
                if (has(kind)) {
                    all.append(all.length() == 0 ? "" : " · ").append(TGHubStrings.exceptionValue(kind, values[kind]));
                }
            }
            return all.toString();
        }

        /** {@code query} in small letters, without "@". */
        boolean matches(String query) {
            final String name = name();
            if ((name == null ? TGHubStrings.unknownChat() : name).toLowerCase(Locale.ROOT).contains(query)) {
                return true;
            }
            final ArrayList<TLRPC.TL_username> more = peer instanceof TLRPC.User ? ((TLRPC.User) peer).usernames : peer instanceof TLRPC.Chat ? ((TLRPC.Chat) peer).usernames : null;
            final String username = peer instanceof TLRPC.User ? ((TLRPC.User) peer).username : peer instanceof TLRPC.Chat ? ((TLRPC.Chat) peer).username : null;
            if (username != null && username.toLowerCase(Locale.ROOT).contains(query)) {
                return true;
            }
            for (int i = 0; more != null && i < more.size(); i++) {
                if (more.get(i).active && more.get(i).username != null && more.get(i).username.toLowerCase(Locale.ROOT).contains(query)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Whether the user can be seen typing there: not in a channel they do not write in. */
    static boolean canType(TLRPC.Chat chat) {
        return !ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.canPost(chat);
    }

    /** All of them, by their names; those without one at the end. Storage queue. */
    static ArrayList<Row> load(int account) {
        final ArrayList<Row> rows = new ArrayList<>();
        for (Map.Entry<Long, int[]> entry : TGHubChatExceptions.all(account).entrySet()) {
            rows.add(new Row(entry.getKey(), entry.getValue(), peer(account, entry.getKey())));
        }
        final Collator collator = Collator.getInstance();
        rows.sort((a, b) -> {
            final String first = a.name(), second = b.name();
            final int order = first == null || second == null ? Boolean.compare(first == null, second == null) : collator.compare(first, second);
            return order != 0 ? order : Long.compare(a.dialogId, b.dialogId);
        });
        return rows;
    }

    /** One chat, with or without exceptions. Storage queue. */
    static Row load(int account, long dialogId) {
        final int[] values = new int[KINDS];
        for (int kind = 0; kind < KINDS; kind++) {
            values[kind] = TGHubChatExceptions.get(account, dialogId, kind);
        }
        return new Row(dialogId, values, peer(account, dialogId));
    }

    private static TLObject peer(int account, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(account);
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        long userId = dialogId;
        if (DialogObject.isEncryptedDialog(dialogId)) {
            final int id = DialogObject.getEncryptedChatId(dialogId);
            TLRPC.EncryptedChat secret = controller.getEncryptedChat(id);
            if (secret == null) {
                secret = storage.getEncryptedChat(id);
            }
            if (secret == null) {
                return null;
            }
            userId = secret.user_id;
        } else if (dialogId < 0) {
            final TLRPC.Chat chat = controller.getChat(-dialogId);
            return chat != null ? chat : storage.getChat(-dialogId);
        }
        final TLRPC.User user = controller.getUser(userId);
        return user != null ? user : storage.getUser(userId);
    }

    /** What the screen shows of them. */
    static ArrayList<Row> shown(List<Row> rows, int kind, String query) {
        String text = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        text = text.startsWith("@") ? text.substring(1) : text;
        final ArrayList<Row> result = new ArrayList<>();
        for (Row row : rows) {
            if (row.has(kind) && (text.isEmpty() || row.matches(text))) {
                result.add(row);
            }
        }
        return result;
    }

    // --- a reset ---

    /** In how many chats the other side would see more after a reset than now. */
    static final class Weaker {
        /** They are read when they are opened, or typing is sent. */
        int always;
        /** They are read only by a message or a reaction from here. */
        int onAction;

        boolean any() {
            return always > 0 || onAction > 0;
        }
    }

    /** It counts what is in effect, the exception together with the account's settings. */
    static Weaker weaker(int account, Collection<Row> rows, int kind) {
        final TGHubGhostMode ghost = TGHubGhostMode.getInstance(account);
        final boolean held = ghost.dontReadMessages(), typing = !ghost.dontSendTyping();
        final boolean onAction = held && ghost.readAfterAction() && !ghost.useScheduledMessages();
        final Weaker result = new Weaker();
        for (Row row : rows) {
            final boolean reads = resets(kind, TGHubChatExceptions.KIND_READ) && row.values[TGHubChatExceptions.KIND_READ] == TGHubChatExceptions.NEVER;
            final boolean types = resets(kind, TGHubChatExceptions.KIND_TYPING) && row.values[TGHubChatExceptions.KIND_TYPING] == TGHubChatExceptions.NEVER;
            result.always += reads && !held || types && typing ? 1 : 0;
            result.onAction += reads && onAction ? 1 : 0;
        }
        return result;
    }

    /**
     * Whether the other devices keep exceptions that are reset here: only those that hide something, for less privacy never
     * travels by itself. Secret chats are on this device only.
     */
    static boolean staysElsewhere(Collection<Row> rows, int kind) {
        for (Row row : rows) {
            for (int one = TGHubChatExceptions.KIND_READ; one <= TGHubChatExceptions.KIND_TYPING; one++) {
                if (!row.secret && resets(kind, one) && row.values[one] == TGHubChatExceptions.NEVER) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean resets(int kind, int one) {
        return kind == ALL || kind == one;
    }

    /** As if each were chosen in the chat's menu, so that TGHub Sync follows the same rules. Sends nothing to Telegram. */
    static void reset(int account, Collection<Row> rows, int kind) {
        for (Row row : rows) {
            for (int one = 0; one < KINDS; one++) {
                if (resets(kind, one) && TGHubChatExceptions.get(account, row.dialogId, one) != TGHubChatExceptions.DEFAULT) {
                    TGHubChatExceptions.set(account, row.dialogId, one, TGHubChatExceptions.DEFAULT);
                }
            }
        }
    }
}
