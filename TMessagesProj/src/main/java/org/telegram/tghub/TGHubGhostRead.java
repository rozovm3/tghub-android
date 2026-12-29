package org.telegram.tghub;

import android.util.LongSparseArray;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

/**
 * TGHub Ghost Mode, reading. While "don't read messages" is on, the automatic paths leave the read
 * mark where it is, whatever the number and kind of the messages: the chat stays unread on this
 * phone too, and only the notifications already shown are dismissed, as a read would dismiss them.
 * Manual reads work as usual ("Mark as read" in the chat list and in notifications, "Read all"),
 * and the message menu gets "Read", which reads up to that message. Secret chats are held too (as
 * in AyuGram Android): their self-destruct timers start when they are read; listens there go as usual.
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
     * Secret chats too, as in AyuGram Android (the owner's decision of 2026-12-21): their self-destruct timers wait
     * until the chat is read.
     */
    public static boolean holdsAutomaticRead(int account, long dialogId) {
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
     * When it is held, the notifications shown for the messages up to {@code maxId} are dismissed; in a secret chat,
     * which reads by date, those up to {@code maxDate}. Not where only a {@code part} of the chat is open: a topic's
     * go with its mark ({@link TGHubSeen}) and those of the other topics stay, and the comments of a post take none
     * away from their group, as in Telegram.
     */
    public static boolean holdsVisibleRead(int account, long dialogId, boolean part, int maxId, int maxDate) {
        if (!holdsAutomaticRead(account, dialogId)) {
            return false;
        }
        if (DialogObject.isEncryptedDialog(dialogId)) {
            if (maxDate > 0) {
                LongSparseArray<Integer> dismissed = dismissedUpTo[account];
                if (dismissed == null) {
                    dismissed = dismissedUpTo[account] = new LongSparseArray<>();
                }
                final Integer previous = dismissed.get(dialogId);
                if (previous == null || previous < maxDate) {
                    dismissed.put(dialogId, maxDate);
                    NotificationsController.getInstance(account).processReadMessages(null, dialogId, maxDate, 0, false);
                }
            }
            return true;
        }
        if (maxId > 0 && !part) {
            LongSparseArray<Integer> dismissed = dismissedUpTo[account];
            if (dismissed == null) {
                dismissed = dismissedUpTo[account] = new LongSparseArray<>();
            }
            final Integer previous = dismissed.get(dialogId);
            if (previous == null || previous < maxId) {
                dismissed.put(dialogId, maxId);
                NotificationsController.getInstance(account).tghubRemoveSeen(dialogId, maxId);
            }
        }
        return true;
    }

    /**
     * Whether a listen of a voice or video message is kept on the phone: the message is marked
     * listened here, {@code readMessageContents} is not sent. View-once and timed media and secret
     * chats still report it: their timers depend on it (in a secret chat it is an encrypted service
     * message, as AyuGram leaves it).
     */
    public static boolean holdsContentRead(MessageObject message) {
        if (message.getId() <= 0 || DialogObject.isEncryptedDialog(message.getDialogId()) || message.isSecretMedia() || message.messageOwner.ttl > 0) {
            return false;
        }
        return holdsAutomaticRead(message.currentAccount, message.getDialogId());
    }

    /** Whether the message menu offers "Read" for this message. */
    public static boolean canReadUntil(ChatActivity chat, MessageObject message) {
        // a secret chat's messages have negative local ids
        final boolean secret = message != null && DialogObject.isEncryptedDialog(message.getDialogId());
        if (message == null || message.isOut() || (secret ? message.getId() >= 0 : message.getId() <= 0) || message.scheduled || message.isSponsored()) {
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
        if (DialogObject.isEncryptedDialog(chat.getDialogId())) {
            readSecretUntil(chat, message, group);
            return;
        }
        MessageObject target = message;
        if (group != null) {
            for (MessageObject groupMessage : group.messages) {
                if (groupMessage.getId() > target.getId() && !TGHubHistory.isDeleted(groupMessage)) { // a saved deleted one is no read position
                    target = groupMessage;
                }
            }
        }
        final int maxId = target.getId();
        final long dialogId = chat.getDialogId();
        final long threadId = chat.getThreadId();
        if (threadId == 0 || chat.getTopicId() != 0) { // the comments of a post say nothing about the rest of their group
            TGHubUnseen.onShown(chat.getCurrentAccount(), dialogId, chat.getTopicId(), maxId);
        }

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
            final TLRPC.Chat channel = chat.replyOriginalChat;
            final int postId = chat.tghubReplyOriginalMessageId();
            if (!chat.isTopic && channel != null && postId != 0) {
                // the channel post's comments counter, here and in the open channel (as the server's
                // updateReadChannelDiscussionInbox does it)
                chat.getMessagesStorage().updateRepliesMaxReadId(channel.id, postId, maxId, unreadLeft, true);
                chat.getNotificationCenter().postNotificationName(NotificationCenter.commentsRead, channel.id, postId, maxId);
            }
        }
        chat.updateVisibleRows();
    }

    /**
     * "Read" in a secret chat: it reads by date (its local ids are negative, newer ones lower), up to this message,
     * the usual way, which starts the self-destruct timers of what it reads.
     */
    private static void readSecretUntil(ChatActivity chat, MessageObject message, MessageObject.GroupedMessages group) {
        MessageObject target = message;
        if (group != null) {
            for (MessageObject groupMessage : group.messages) {
                if (groupMessage.messageOwner.date > target.messageOwner.date) {
                    target = groupMessage;
                }
            }
        }
        final int maxDate = target.messageOwner.date;
        int maxNegativeId = target.getId();
        int read = 0;
        for (MessageObject object : chat.messages) {
            if (object.isOut() || object.getId() >= 0 || !object.isUnread() || object.messageOwner.date > maxDate) {
                continue;
            }
            object.setIsRead();
            maxNegativeId = Math.min(maxNegativeId, object.getId());
            read++;
        }
        chat.getMessagesController().markDialogAsRead(chat.getDialogId(), Integer.MIN_VALUE, maxNegativeId, maxDate, false, 0, read, true, 0);
        chat.updateVisibleRows();
    }
}
