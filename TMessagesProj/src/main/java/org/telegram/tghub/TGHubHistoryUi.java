package org.telegram.tghub;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;

/**
 * The message history in the chat screen: the message menu of a saved deleted message (spec, "Как показывается":
 * copy, open and save media, "История изменений", "Удалить у себя"; no reply, forward, reaction, edit, pin or
 * "Прочитать": the message has no server id any more), and the chat's "Удалённые сообщения".
 */
public final class TGHubHistoryUi {

    public static final int OPTION_EDIT_HISTORY = 0x7648;
    public static final int OPTION_DELETE_FOR_ME = 0x7649;
    public static final int OPTION_MARK_VIEWED = 0x764A;

    private TGHubHistoryUi() {
    }

    /** What a saved deleted message's menu cannot have: everything that asks the server about the message. */
    private static boolean forbiddenForDeleted(int option) {
        switch (option) {
            case ChatActivity.OPTION_RETRY:
            case ChatActivity.OPTION_DELETE:
            case ChatActivity.OPTION_FORWARD:
            case ChatActivity.OPTION_REPLY:
            case ChatActivity.OPTION_EDIT:
            case ChatActivity.OPTION_PIN:
            case ChatActivity.OPTION_UNPIN:
            case ChatActivity.OPTION_COPY_LINK:
            case ChatActivity.OPTION_REPORT_CHAT:
            case ChatActivity.OPTION_CANCEL_SENDING:
            case ChatActivity.OPTION_UNVOTE:
            case ChatActivity.OPTION_STOP_POLL_OR_QUIZ:
            case ChatActivity.OPTION_VIEW_REPLIES_OR_THREAD:
            case ChatActivity.OPTION_STATISTICS:
            case ChatActivity.OPTION_TRANSCRIBE:
            case ChatActivity.OPTION_SEND_NOW:
            case ChatActivity.OPTION_EDIT_SCHEDULE_TIME:
            case ChatActivity.OPTION_FACT_CHECK:
            case ChatActivity.OPTION_EDIT_PRICE:
            case ChatActivity.OPTION_EDIT_TODO:
            case ChatActivity.OPTION_ADD_TO_TODO:
            case ChatActivity.OPTION_SUGGESTION_EDIT_PRICE:
            case ChatActivity.OPTION_SUGGESTION_EDIT_TIME:
            case ChatActivity.OPTION_SUGGESTION_EDIT_MESSAGE:
            case ChatActivity.OPTION_SUGGESTION_ADD_OFFER:
            case ChatActivity.OPTION_VIEW_STATISTICS:
            case ChatActivity.OPTION_STOP_LIVE_LOCATION:
            case TGHubGhostRead.OPTION_READ:
                return true;
            default:
                return false;
        }
    }

    /** Hook at the end of {@code ChatActivity.fillMessageMenu}. */
    public static void fillMenu(MessageObject message, ArrayList<Integer> icons, ArrayList<CharSequence> items, ArrayList<Integer> options) {
        if (message == null) {
            return;
        }
        final boolean deleted = TGHubHistory.isDeleted(message);
        if (deleted) {
            for (int i = options.size() - 1; i >= 0; i--) {
                if (forbiddenForDeleted(options.get(i))) {
                    options.remove(i);
                    items.remove(i);
                    icons.remove(i);
                }
            }
        }
        if (TGHubCopyRequests.isUnknown(message.getDocument())) { // it came through Sync: Telegram cannot keep what it does not have
            for (int i = options.size() - 1; i >= 0; i--) {
                final int option = options.get(i);
                if (option == ChatActivity.OPTION_ADD_TO_GIFS || option == ChatActivity.OPTION_ADD_TO_STICKERS_OR_MASKS
                    || option == ChatActivity.OPTION_ADD_STICKER_TO_FAVORITES || option == ChatActivity.OPTION_DELETE_STICKER_FROM_FAVORITES) {
                    options.remove(i);
                    items.remove(i);
                    icons.remove(i);
                }
            }
        }
        if (TGHubHistory.closesForwarding(message)) { // a kept self-destructing medium: saved, not forwarded or shared
            for (int i = options.size() - 1; i >= 0; i--) {
                final int option = options.get(i);
                if (option == ChatActivity.OPTION_FORWARD || option == ChatActivity.OPTION_SHARE) {
                    options.remove(i);
                    items.remove(i);
                    icons.remove(i);
                }
            }
        }
        if (TGHubHistory.hasEdits(message) && TGHubInterface.is(TGHubInterface.Option.MENU_EDIT_HISTORY)) {
            options.add(OPTION_EDIT_HISTORY);
            items.add(TGHubStrings.editHistory());
            icons.add(R.drawable.msg_recent);
        }
        if (!deleted && TGHubHistory.canMarkViewed(message)) {
            options.add(OPTION_MARK_VIEWED);
            items.add(TGHubStrings.markAsViewed());
            icons.add(R.drawable.msg_view_file);
        }
        if (deleted) {
            options.add(OPTION_DELETE_FOR_ME);
            items.add(TGHubStrings.deleteForMe());
            icons.add(R.drawable.msg_delete);
        }
    }

    /** Whether a reaction, a reply by swipe or a double tap is refused on this message. */
    public static boolean isReadOnly(MessageObject message) {
        return TGHubHistory.isDeleted(message);
    }

    /** Hook in {@code ChatActivity.processSelectedOption}. Returns whether the option was ours. */
    public static boolean onOption(ChatActivity chat, int option, MessageObject message, MessageObject.GroupedMessages group) {
        if (option == OPTION_EDIT_HISTORY) {
            chat.presentFragment(new TGHubEditHistoryActivity(message.getDialogId(), message.getId(), message));
            return true;
        }
        if (option == OPTION_DELETE_FOR_ME) {
            final ArrayList<Integer> ids = new ArrayList<>();
            if (group != null) {
                for (MessageObject object : group.messages) {
                    if (TGHubHistory.isDeleted(object)) {
                        ids.add(object.getId());
                    }
                }
            } else {
                ids.add(message.getId());
            }
            if (TGHubSync.getInstance(chat.getCurrentAccount()).isMember()) {
                TGHubSyncUi.confirmErase(chat, TGHubStrings.deleteForMe(), TGHubStrings.deleteForMeConfirm(), everywhere -> removeFromChat(chat, message.getDialogId(), ids, everywhere));
            } else {
                removeFromChat(chat, message.getDialogId(), ids, false);
            }
            return true;
        }
        if (option == OPTION_MARK_VIEWED) {
            TGHubHistory.markViewed(chat.getCurrentAccount(), message);
            return true;
        }
        return false;
    }

    /**
     * The chat menu's "TGHub" submenu for this chat: "Удалённые сообщения" and "Очистить удалённые", secret chats
     * included; the exceptions for the whole chat only, not a topic or comments, none in Saved Messages; no "Печатает"
     * in a channel where the user cannot post. In a secret chat all three: its "Сохранение" keeps what the other side
     * and the timers delete, its "Чтение" holds the reads and with them the self-destruct timers.
     */
    public static TGHubChatMenu createChatMenu(ChatActivity chat, android.content.Context context, org.telegram.ui.Components.PopupSwipeBackLayout swipeBack, Runnable dismiss) {
        final int account = chat.getCurrentAccount();
        final long dialogId = chat.getDialogId();
        final TLRPC.Chat currentChat = chat.getCurrentChat();
        final TLRPC.User currentUser = chat.getCurrentUser();
        final boolean wholeChat = !chat.isTopic && chat.getThreadId() == 0 && !(currentUser != null && currentUser.self);
        final boolean cannotPost = ChatObject.isChannelAndNotMegaGroup(currentChat) && !ChatObject.canPost(currentChat);
        final boolean[] exceptions = {
            wholeChat,
            wholeChat,
            wholeChat && !cannotPost
        };
        return new TGHubChatMenu(context, account, dialogId, true, exceptions, swipeBack, new TGHubChatMenu.Callback() {
            @Override
            public void dismiss() {
                dismiss.run();
            }

            @Override
            public void openDeletedMessages() {
                chat.presentFragment(new TGHubDeletedMessagesActivity(dialogId, chat));
            }

            @Override
            public void clearDeleted() {
                confirmClearDeleted(chat, dialogId);
            }
        }, chat.getResourceProvider());
    }

    /** "Очистить удалённые": the chat's saved deleted messages go, here and in the open chat; nothing goes to the server. */
    public static void confirmClearDeleted(ChatActivity chat, long dialogId) {
        if (chat.getParentActivity() == null) {
            return;
        }
        final int account = chat.getCurrentAccount();
        TGHubSyncUi.confirmErase(chat, TGHubStrings.clearDeletedInChat(), TGHubStrings.clearDeletedInChatConfirm(), everywhere -> clearDeleted(account, chat, dialogId, everywhere));
    }

    /** {@code chat}: the open one, or null. */
    static void clearDeleted(int account, ChatActivity chat, long dialogId, boolean everywhere) {
        org.telegram.messenger.MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<Integer> ids = new ArrayList<>();
            for (TGHubHistoryStore.Saved saved : TGHubHistoryStore.getInstance(account).listDeleted(dialogId, null)) {
                ids.add(saved.mid);
            }
            TGHubHistoryStore.getInstance(account).clearDeleted(dialogId, everywhere);
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                if (chat != null) {
                    removeFromChat(chat, dialogId, ids, false);
                } else {
                    TGHubHistory.removeForMe(account, dialogId, ids, false);
                }
            });
        });
    }

    /** "Удалить у себя": gone from the saved ones and from the open chat; nothing goes to the server. */
    public static void removeFromChat(ChatActivity chat, long dialogId, ArrayList<Integer> ids, boolean everywhere) {
        if (ids.isEmpty()) {
            return;
        }
        final int account = chat.getCurrentAccount();
        TGHubHistory.removeForMe(account, dialogId, ids, everywhere);
        final TLRPC.Chat currentChat = chat.getCurrentChat();
        final long channelId = ChatObject.isChannel(currentChat) ? currentChat.id : 0;
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.messagesDeleted, ids, channelId, false);
    }
}
