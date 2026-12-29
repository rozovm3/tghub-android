package org.telegram.tghub;

import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;

/**
 * TGHub: the rows of topics, and of the users in a channel's direct messages, in a list that is open. Telegram fills
 * them again when the topics change; the mark of what is seen ({@link TGHubSeen}) and the deleted messages that are not
 * ({@link TGHubUnseen}) change without that, here or on another device. Only the rows on the screen that would show
 * something else are filled again, nothing is loaded. UI thread.
 */
public final class TGHubTopicRows {

    private static final class Row {
        final int account;
        final long dialogId;
        final TLRPC.TL_forumTopic topic;

        Row(int account, long dialogId, TLRPC.TL_forumTopic topic) {
            this.account = account;
            this.dialogId = dialogId;
            this.topic = topic;
        }
    }

    private static final ShownRows<View, Row> rows = new ShownRows<>(TGHubTopicRows::shown);

    private TGHubTopicRows() {
    }

    private static int[] shown(Row row) {
        final TLRPC.TL_forumTopic topic = row.topic;
        final long topicId = TGHubSeen.topicId(row.account, row.dialogId, topic);
        final TLRPC.Message message = TGHubDeletedPreview.topicMessage(row.account, row.dialogId, topic);
        return new int[]{
            TGHubSeen.unread(row.account, row.dialogId, topicId, topic.unread_count),
            TGHubSeen.mentions(row.account, row.dialogId, topicId, topic.unread_count, topic.unread_mentions_count),
            TGHubSeen.reactions(row.account, row.dialogId, topicId, topic.unread_count, topic.unread_reactions_count),
            message == null ? 0 : message.id
        };
    }

    /** Hook where a row or a tab is filled; {@code topic}: a topic, or anything else in another kind of row. */
    public static void filled(View row, int account, long dialogId, Object topic) {
        rows.filled(row, topic instanceof TLRPC.TL_forumTopic ? new Row(account, dialogId, (TLRPC.TL_forumTopic) topic) : null);
    }

    /** Hook at {@code NotificationCenter.updateInterfaces} in such a list. */
    public static void onUpdate(int mask, RecyclerView list) {
        if ((mask & MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE) == 0 || list == null || list.getAdapter() == null) {
            return;
        }
        if (list.isComputingLayout()) {
            list.post(() -> onUpdate(mask, list));
            return;
        }
        for (int a = 0; a < list.getChildCount(); a++) {
            final View row = list.getChildAt(a);
            if (!rows.isOld(row)) {
                continue;
            }
            final RecyclerView.ViewHolder holder = list.getChildViewHolder(row);
            final int position = list.getChildAdapterPosition(row);
            if (holder != null && !holder.shouldIgnore() && position >= 0) { // as AndroidUtilities.updateVisibleRow
                list.getAdapter().onBindViewHolder(holder, position);
            }
        }
    }
}
