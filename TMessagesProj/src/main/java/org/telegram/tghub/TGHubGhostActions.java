package org.telegram.tghub;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.utils.EphemeralMessagesHelper;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * TGHub Ghost Mode v2: what happens around the user's own actions (sending a message, a reaction):
 * "Send without sound", "Use scheduled messages", "Read on interaction", "Go offline automatically".
 * Behaviour and tests: docs/spec/ghost-mode.md in the TGHub repository.
 */
public final class TGHubGhostActions {

    private TGHubGhostActions() {
    }

    /**
     * The delay of a message sent as scheduled: 12 s, and with files 12 s plus about 0.7 s a
     * megabyte (7 s at least) for the upload. AyuGram's rule.
     */
    static int scheduleDelay(long mediaBytes) {
        if (mediaBytes <= 0) {
            return 12;
        }
        final double megabytes = mediaBytes / 1024.0 / 1024.0;
        return 12 + (int) Math.max(6, Math.ceil(megabytes * 0.7)) + 1;
    }

    /** Bytes to upload for this message, 0 for a file of unknown size, -1 without one. */
    private static long mediaBytes(SendMessagesHelper.SendMessageParams params) {
        long size = -1;
        if (params.document != null) {
            size = Math.max(0, params.document.size);
        } else if (params.photo != null) {
            size = 0;
            for (TLRPC.PhotoSize photoSize : params.photo.sizes) {
                size = Math.max(size, photoSize.size);
            }
        } else {
            return -1;
        }
        if (params.videoEditedInfo != null && params.videoEditedInfo.estimatedSize > 0) {
            size = Math.max(size, params.videoEditedInfo.estimatedSize);
        }
        if (size <= 0 && !TextUtils.isEmpty(params.path)) {
            size = new File(params.path).length();
        }
        return size;
    }

    /** An album's messages share the schedule time of its first one (the album is one request). */
    private static final HashMap<String, Integer> albumScheduleTimes = new HashMap<>();

    /**
     * The schedule times "Use scheduled messages" gave, per account and chat: a scheduled message with one of these
     * dates is ours, and the chat stays open instead of Telegram's jump to the scheduled messages.
     */
    private static final HashMap<String, ArrayList<Integer>> ownScheduleTimes = new HashMap<>();

    private static void rememberScheduled(int account, long peer, int time) {
        synchronized (ownScheduleTimes) {
            final String key = account + "_" + peer;
            ArrayList<Integer> times = ownScheduleTimes.get(key);
            if (times == null) {
                if (ownScheduleTimes.size() > 32) {
                    ownScheduleTimes.clear();
                }
                ownScheduleTimes.put(key, times = new ArrayList<>());
            }
            if (!times.contains(time)) {
                if (times.size() > 32) {
                    times.remove(0);
                }
                times.add(time);
            }
        }
    }

    /** Whether this scheduled message was scheduled by "Use scheduled messages" (ChatActivity: don't open the list). */
    public static boolean scheduledByGhostMode(int account, long peer, MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return false;
        }
        synchronized (ownScheduleTimes) {
            final ArrayList<Integer> times = ownScheduleTimes.get(account + "_" + peer);
            return times != null && times.contains(message.messageOwner.date);
        }
    }

    /**
     * Whether a message typed in this chat will go out scheduled by "Use scheduled messages" (the input field: clear
     * it at once, as for a scheduled send, since the message does not appear in the chat).
     */
    public static boolean willSchedule(int account, long peer, long payStars) {
        return payStars <= 0 && MessagesController.getInstance(account).getSendPaidMessagesStars(peer) <= 0 && schedules(account, peer);
    }

    private static boolean schedules(int account, long peer) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(account);
        return ghostMode.useScheduledMessages() && ghostMode.isGhostModeActive()
            && !DialogObject.isEncryptedDialog(peer) && peer != UserConfig.getInstance(account).getClientUserId();
    }

    private static boolean silences(int account, long peer) {
        return !DialogObject.isEncryptedDialog(peer) && TGHubGhostMode.getInstance(account).shouldSendWithoutSound();
    }

    /**
     * Hook at the top of {@code SendMessagesHelper.sendMessage(SendMessageParams)}, which every message
     * sent from a chat, the attach menu or "Share" goes through: "Send without sound" and "Use
     * scheduled messages" on its parameters, then "Read on interaction". Left as they are: a resent
     * message, quick replies and business templates, a bot's ephemeral messages; already scheduled
     * and paid messages are not scheduled.
     */
    public static void beforeSend(int account, SendMessagesHelper.SendMessageParams params) {
        if (params == null || params.retryMessageObject != null || params.peer == 0) {
            return;
        }
        final SendMessageChatArguments arguments = params.sendMessageChatArguments;
        if (params.quick_reply_shortcut != null || params.quick_reply_shortcut_id != 0
            || arguments != null && (arguments.welcomeMessageChatId != 0 || arguments.quickReplyShortcut != null || arguments.quickReplyShortcutId != 0)) {
            return;
        }
        final String text = !TextUtils.isEmpty(params.caption) ? params.caption : params.message;
        if (params.ephemeralReceiverBotId != 0 || params.replyToMsg != null && params.replyToMsg.isEphemeral()
            || EphemeralMessagesHelper.getInstance(account).getEphemeralCommandBotId(text, params.peer) != 0) {
            return;
        }
        final long peer = params.peer;

        if (silences(account, peer)) {
            params.notify = false;
        }
        if (params.scheduleDate == 0 && params.payStars <= 0 && params.stars <= 0
            && MessagesController.getInstance(account).getSendPaidMessagesStars(peer) <= 0 && schedules(account, peer)) {
            final String groupId = params.params != null ? params.params.get("groupId") : null;
            final boolean album = groupId != null && !"0".equals(groupId);
            Integer time = album ? albumScheduleTimes.get(groupId) : null;
            if (time == null) {
                final long bytes = mediaBytes(params);
                time = ConnectionsManager.getInstance(account).getCurrentTime() + scheduleDelay(bytes < 0 ? 0 : Math.max(1, bytes));
                if (album) {
                    if (albumScheduleTimes.size() > 16) {
                        albumScheduleTimes.clear();
                    }
                    albumScheduleTimes.put(groupId, time);
                }
            }
            params.scheduleDate = time;
            rememberScheduled(account, peer, time);
        }
        afterSend(account, peer, params.replyToTopMsg);
    }

    /** Hook in the forwarding {@code sendMessage}: its "notify" under "Send without sound". */
    public static boolean forwardNotify(int account, long peer, boolean notify) {
        return notify && !silences(account, peer);
    }

    /** Hook in the forwarding {@code sendMessage}: its schedule date under "Use scheduled messages". */
    public static int forwardScheduleDate(int account, long peer, int scheduleDate, long payStars) {
        if (scheduleDate != 0 || payStars > 0 || MessagesController.getInstance(account).getSendPaidMessagesStars(peer) > 0 || !schedules(account, peer)) {
            return scheduleDate;
        }
        final int time = ConnectionsManager.getInstance(account).getCurrentTime() + scheduleDelay(0);
        rememberScheduled(account, peer, time);
        return time;
    }

    /** After messages were handed over for sending: "Read on interaction", "Go offline automatically". */
    public static void afterSend(int account, long peer, MessageObject threadMessage) {
        long threadId = 0;
        if (threadMessage != null && ChatObject.isForum(account, peer)) {
            threadId = threadMessage.getId();
        } else if (peer < 0 && threadMessage != null && threadMessage.getId() > 0 && threadMessage.getDialogId() == peer) {
            readThreadAfterAction(account, peer, threadMessage.getId(), threadMessage); // comments: only this thread
            watchDeliveries(account);
            return;
        }
        readAfterAction(account, peer, threadId);
        watchDeliveries(account);
    }

    /** Hook in {@code SendMessagesHelper.sendReaction}, the point of all message reactions. */
    public static void afterReaction(int account, MessageObject message, ArrayList<?> reactions) {
        if (message == null || reactions == null || reactions.isEmpty()) {
            return;
        }
        final long dialogId = message.getDialogId();
        long threadId = 0;
        if (ChatObject.isForum(account, dialogId)) {
            threadId = MessageObject.getTopicId(account, message.messageOwner, true);
        } else if (dialogId < 0) {
            final ChatActivity thread = openThread(dialogId, 0);
            if (thread != null) {
                readThreadAfterAction(account, dialogId, thread.getThreadId(), null); // a reaction in comments
                sendOfflineAfterAction(account, 2000);
                return;
            }
        }
        readAfterAction(account, dialogId, threadId);
        sendOfflineAfterAction(account, 2000);
    }

    /**
     * "Read on interaction": while reads are held back, a message or a reaction sent to a chat reads
     * it up to its newest message, as AyuGram does; in a forum, the topic; a secret chat by date. Not
     * a chat that is "Никогда не читать". Off while "Use scheduled messages" is on (the settings screen turns one off when
     * the other is turned on; both may still be on from an older version).
     */
    static void readAfterAction(int account, long dialogId, long threadId) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(account);
        if (!ghostMode.readAfterAction() || ghostMode.useScheduledMessages()
                || !TGHubGhostRead.holdsAutomaticRead(account, dialogId)
                || TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_READ) == TGHubChatExceptions.NEVER) {
            return; // "Никогда не читать": only "Прочитать" reads that chat
        }
        final MessagesController messagesController = MessagesController.getInstance(account);
        if (dialogId < 0 && ChatObject.isForum(account, dialogId)) {
            final long chatId = -dialogId;
            final long topicId = threadId != 0 ? threadId : 1;
            final TLRPC.TL_forumTopic topic = messagesController.getTopicsController().findTopic(chatId, topicId);
            if (topic == null || topic.top_message <= 0 || topic.unread_count <= 0 && topic.read_inbox_max_id >= topic.top_message) {
                return;
            }
            messagesController.markDialogAsRead(dialogId, topic.top_message, topic.top_message, 0, false, topicId, 0, true, 0);
            org.telegram.messenger.MessagesStorage.getInstance(account).updateRepliesMaxReadId(chatId, topicId, topic.top_message, 0, true);
            return;
        }
        final TLRPC.Dialog dialog = messagesController.dialogs_dict.get(dialogId);
        if (DialogObject.isEncryptedDialog(dialogId)) {
            // A secret chat reads by date, up to now: its newest message is the one just sent (starts the timers)
            if (dialog != null && dialog.unread_count > 0) {
                final int now = org.telegram.tgnet.ConnectionsManager.getInstance(account).getCurrentTime();
                messagesController.markDialogAsRead(dialogId, Integer.MIN_VALUE, dialog.top_message, Math.max(now, dialog.last_message_date), false, 0, 0, true, 0);
            }
            return;
        }
        if (dialog == null || dialog.top_message <= 0 || dialog.unread_count <= 0 && dialog.read_inbox_max_id >= dialog.top_message) {
            return;
        }
        int date = 0;
        final ArrayList<MessageObject> top = messagesController.dialogMessage.get(dialogId);
        if (top != null && !top.isEmpty()) {
            date = top.get(0).messageOwner.date;
        }
        messagesController.markDialogAsRead(dialogId, dialog.top_message, dialog.top_message, date, false, 0, 0, true, 0);
    }

    /** The open comments of this discussion group ({@code threadId} 0: any thread), if it is the screen in front. */
    private static ChatActivity openThread(long dialogId, long threadId) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (!(fragment instanceof ChatActivity)) {
            return null;
        }
        final ChatActivity chat = (ChatActivity) fragment;
        if (chat.getDialogId() != dialogId || chat.isTopic || chat.getThreadId() == 0 || chat.getChatMode() != 0
                || threadId != 0 && chat.getThreadId() != threadId) {
            return null;
        }
        return chat;
    }

    /**
     * "Read on interaction" in comments: only this thread is read, up to its newest comment, as "Read" reads it
     * (the owner's decision of 2026-12-21; AyuGram reads the whole discussion group).
     */
    private static void readThreadAfterAction(int account, long dialogId, long threadId, MessageObject threadMessage) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(account);
        if (!ghostMode.readAfterAction() || ghostMode.useScheduledMessages()
                || !TGHubGhostRead.holdsAutomaticRead(account, dialogId)
                || TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_READ) == TGHubChatExceptions.NEVER) {
            return;
        }
        final ChatActivity chat = openThread(dialogId, threadId);
        int maxId = 0;
        if (chat != null) {
            for (MessageObject object : chat.messages) {
                if (object.getDialogId() == dialogId && object.getId() > maxId && !object.scheduled && !TGHubHistory.isDeleted(object)) {
                    maxId = object.getId();
                }
            }
        }
        if (threadMessage != null && threadMessage.messageOwner.replies != null) {
            maxId = Math.max(maxId, threadMessage.messageOwner.replies.max_id);
        }
        if (maxId <= 0) {
            return;
        }
        if (threadMessage != null && threadMessage.messageOwner.replies != null && threadMessage.messageOwner.replies.read_max_id >= maxId) {
            return; // nothing unread
        }
        final MessagesController messagesController = MessagesController.getInstance(account);
        messagesController.markDialogAsRead(dialogId, maxId, maxId, 0, false, threadId, 0, true, 0);
        final org.telegram.messenger.MessagesStorage storage = org.telegram.messenger.MessagesStorage.getInstance(account);
        storage.updateRepliesMaxReadId(-dialogId, threadId, maxId, 0, true);
        if (chat != null && chat.replyOriginalChat != null && chat.tghubReplyOriginalMessageId() != 0) {
            storage.updateRepliesMaxReadId(chat.replyOriginalChat.id, chat.tghubReplyOriginalMessageId(), maxId, 0, true);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.commentsRead, chat.replyOriginalChat.id, chat.tghubReplyOriginalMessageId(), maxId);
        }
    }

    private static final boolean[] watching = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    /** "Go offline automatically" after a delivered message: one request after the last of a burst (each delivery postpones it). */
    private static void watchDeliveries(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            if (watching[account]) {
                return;
            }
            watching[account] = true;
            NotificationCenter.getInstance(account).addObserver((id, acc, args) -> {
                if (id == NotificationCenter.messageReceivedByServer) {
                    sendOfflineAfterAction(acc, 500);
                }
            }, NotificationCenter.messageReceivedByServer);
        });
    }

    /**
     * Hook in {@code ChatActivity}: the server has taken "Отправить сейчас" of scheduled messages. It shows the account
     * online as after any message sent, but no {@code messageReceivedByServer} comes for them. Any thread.
     */
    public static void onScheduledSentNow(int account) {
        sendOfflineAfterAction(account, 500);
    }

    private static final Runnable[] offlineRequests = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];

    /**
     * A sent message or reaction makes the server show the account online, so one
     * {@code account.updateStatus(offline: true)} follows it. Only while the app itself sends no
     * "online" ("Don't send online" on): otherwise its own 30-second online repeats would fight this.
     * One request per burst of actions, never on a timer of its own.
     */
    static void sendOfflineAfterAction(int account, long delayMs) {
        AndroidUtilities.runOnUIThread(() -> {
            if (!TGHubGhostMode.getInstance(account).sendOfflineAfterAction()) {
                return;
            }
            if (offlineRequests[account] != null) {
                AndroidUtilities.cancelRunOnUIThread(offlineRequests[account]);
            }
            final Runnable request = () -> {
                offlineRequests[account] = null;
                if (TGHubGhostMode.getInstance(account).sendOfflineAfterAction()) {
                    TGHubGhostOnline.sendOffline(account);
                }
            };
            offlineRequests[account] = request;
            AndroidUtilities.runOnUIThread(request, delayMs);
        });
    }
}
