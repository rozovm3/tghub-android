package org.telegram.tghub;

import android.util.LongSparseArray;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

/**
 * TGHub Ghost Mode, reading. While "don't read messages" is on, the automatic paths leave the read
 * mark where it is, whatever the number and kind of the messages: the chat stays unread on this
 * phone too, and only the notifications already shown are dismissed, as a read would dismiss them.
 * Manual reads work as usual ("Mark as read" in the chat list and in notifications, "Read all"),
 * and the message menu gets "Read", which reads up to that message. Secret chats read as usual:
 * reading starts their self-destruct timers.
 */
public final class TGHubGhostRead {

    /** The message menu's "Read" option, far from upstream's option ids (0–119). */
    public static final int OPTION_READ = 0x7647;

    @SuppressWarnings("unchecked")
    private static final LongSparseArray<Integer>[] dismissedUpTo = new LongSparseArray[UserConfig.MAX_ACCOUNT_COUNT];

    private TGHubGhostRead() {
    }

    /**
     * Whether an automatic or implicit read of this chat is held back: the chat's "Чтение" exception ("Никогда не
     * читать" holds even with Ghost Mode off, "Всегда читать" reads even with it on), else "Не читать сообщения".
     */
    public static boolean holdsAutomaticRead(int account, long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return false;
        }
        final int exception = TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_READ);
        if (exception != TGHubChatExceptions.DEFAULT) {
            return exception == TGHubChatExceptions.NEVER;
        }
        return TGHubGhostMode.getInstance(account).dontReadMessages();
    }

    /** Whether reads may be held in any chat: "Не читать сообщения", or a chat's "Никогда не читать". */
    public static boolean holdsAnywhere(int account) {
        return TGHubGhostMode.getInstance(account).dontReadMessages()
            || TGHubChatExceptions.any(account, TGHubChatExceptions.KIND_READ, TGHubChatExceptions.NEVER);
    }

    /**
     * The open chat's read of what is on screen ({@code ChatActivity.updateMessagesVisiblePart}).
     * When it is held, the notifications shown for the messages up to {@code maxId} are dismissed.
     */
    public static boolean holdsVisibleRead(int account, long dialogId, int maxId) {
        if (!holdsAutomaticRead(account, dialogId)) {
            return false;
        }
        if (maxId > 0) {
            LongSparseArray<Integer> dismissed = dismissedUpTo[account];
            if (dismissed == null) {
                dismissed = dismissedUpTo[account] = new LongSparseArray<>();
            }
            final Integer previous = dismissed.get(dialogId);
            if (previous == null || previous < maxId) {
                dismissed.put(dialogId, maxId);
                NotificationsController.getInstance(account).processReadMessages(null, dialogId, 0, maxId, false);
            }
        }
        return true;
    }

    /**
     * Whether a listen of a voice or video message is kept on the phone: the message is marked
     * listened here, {@code readMessageContents} is not sent. View-once and timed media and secret
     * chats still report it: their timers depend on it.
     */
    public static boolean holdsContentRead(MessageObject message) {
        if (message.getId() <= 0 || message.isSecretMedia() || message.messageOwner.ttl > 0) {
            return false;
        }
        return holdsAutomaticRead(message.currentAccount, message.getDialogId());
    }

    /** Whether the message menu offers "Read" for this message. */
    public static boolean canReadUntil(ChatActivity chat, MessageObject message) {
        if (message == null || message.isOut() || message.getId() <= 0 || message.scheduled || message.isSponsored()) {
            return false;
        }
        if (chat.getChatMode() != 0 || !holdsAutomaticRead(chat.getCurrentAccount(), chat.getDialogId())) {
            return false;
        }
        return true;
    }

    /**
     * "Read": moves the read mark of the chat, or of the topic or comments thread, up to this message
     * (the last one of an album), on the phone and on the server. The messages below stay unread.
     * Listens of voice and video messages are not reported.
     */
    public static void readUntil(ChatActivity chat, MessageObject message, MessageObject.GroupedMessages group) {
        MessageObject target = message;
        if (group != null) {
            for (MessageObject groupMessage : group.messages) {
                if (groupMessage.getId() > target.getId()) {
                    target = groupMessage;
                }
            }
        }
        final int maxId = target.getId();
        final long dialogId = chat.getDialogId();
        final long threadId = chat.getThreadId();

        int read = 0;
        int unreadLeft = 0;
        for (MessageObject object : chat.messages) {
            if (object.isOut() || object.getId() <= 0 || !object.isUnread()) {
                continue;
            }
            if (object.getId() <= maxId) {
                object.setIsRead();
                read++;
            } else {
                unreadLeft++;
            }
        }

        final MessagesController messagesController = chat.getMessagesController();
        messagesController.markDialogAsRead(dialogId, maxId, maxId, target.messageOwner.date, false, threadId, read, true, 0);
        if (threadId != 0) {
            final TLRPC.Chat currentChat = chat.getCurrentChat();
            final TLRPC.User currentUser = chat.getCurrentUser();
            final long chatId = currentChat != null ? currentChat.id : (currentUser != null ? -currentUser.id : 0);
            if (chatId != 0) {
                chat.getMessagesStorage().updateRepliesMaxReadId(chatId, threadId, maxId, unreadLeft, true);
            }
        }
        chat.updateVisibleRows();
    }
}
