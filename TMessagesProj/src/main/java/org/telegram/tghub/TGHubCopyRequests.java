package org.telegram.tghub;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tghub.sync.Translator;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.RequestDelegateTimestamp;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tgnet.tl.TL_ephemeral;
import org.telegram.tgnet.tl.TL_feed;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.tgnet.tl.TL_stats;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * TGHub message history: a saved copy of a deleted message asks Telegram for nothing. Telegram has no such message any
 * more, and Telegram's own application does not ask about one it has removed. One filter in the network point every
 * Java request goes through ({@code ConnectionsManager.sendRequestInternal}): out of a list of messages the copies are
 * left out, a request about nothing but copies ends here as Telegram would end it.
 *
 * Not here: deleting (a message kept with "Оставить у себя" is a copy before its deletion is sent, see {@link
 * #withoutCopies}) and reporting spam with it; scheduled and quick reply messages, whose numbers are their own; a place
 * in the history ({@code offset_id}, {@code max_id}, the start of a thread), which needs no message; sponsored messages.
 *
 * And no file is named to Telegram that it does not know: the media of a copy that has come through Sync have a number
 * made up here and no access hash. To send one is possible, Telegram's own code uploads it then as a new file.
 */
public final class TGHubCopyRequests {

    interface Copies {
        /** {@code dialogId} 0: any chat but channels and supergroups, their messages are numbered together. */
        boolean has(long dialogId, int id);
    }

    private static final long SELF = Long.MIN_VALUE;

    private TGHubCopyRequests() {
    }

    /** Hook in {@code ConnectionsManager.sendRequestInternal}: whether the request is about copies only; else they are taken out of it. */
    public static boolean holds(int account, TLObject request) {
        return namesUnknownFile(request) || holds(request, (dialogId, id) -> TGHubHistory.isCopy(account, dialogId == SELF ? UserConfig.getInstance(account).getClientUserId() : dialogId, id));
    }

    /** Ends a held request as Telegram does when there is no such message. */
    public static void complete(RequestDelegate onComplete, RequestDelegateTimestamp onCompleteTimestamp) {
        final TLRPC.TL_error error = new TLRPC.TL_error();
        error.code = 400;
        error.text = "MESSAGE_ID_INVALID";
        if (onComplete != null) {
            onComplete.run(null, error);
        } else if (onCompleteTimestamp != null) {
            onCompleteTimestamp.run(null, error, 0);
        }
    }

    /** Hook in {@code MessagesController.deleteMessages}, before the messages become copies: those to be deleted by the server. */
    public static ArrayList<Integer> withoutCopies(int account, long dialogId, ArrayList<Integer> ids) {
        return left(ids, dialogId, (dialog, id) -> TGHubHistory.isCopy(account, dialog, id));
    }

    /** Which of these are copies now: a deletion makes copies of others. */
    public static HashSet<MessageObject> copies(ArrayList<MessageObject> messages) {
        final HashSet<MessageObject> result = new HashSet<>();
        for (MessageObject message : messages) {
            if (TGHubHistory.isDeleted(message)) {
                result.add(message);
            }
        }
        return result;
    }

    /** Whether Telegram has never had this file: its number was made up when it came through Sync. */
    public static boolean isUnknown(TLRPC.Document document) {
        return document != null && document.id != 0 && document.access_hash == 0 && document.dc_id == Translator.NOWHERE;
    }

    /** {@link #isUnknown(TLRPC.Document)} for the photo or file of a message. */
    static boolean isUnknown(TLRPC.Message message) {
        final TLRPC.MessageMedia media = message == null ? null : message.media;
        return media != null && (isUnknown(media.document) || media.photo != null && media.photo.id != 0 && media.photo.access_hash == 0 && media.photo.dc_id == Translator.NOWHERE);
    }

    /** A number without an access hash is never one of Telegram's. */
    static boolean namesUnknownFile(TLObject request) {
        if (request instanceof TLRPC.TL_messages_saveGif) {
            return isUnknown(((TLRPC.TL_messages_saveGif) request).id);
        } else if (request instanceof TLRPC.TL_messages_faveSticker) {
            return isUnknown(((TLRPC.TL_messages_faveSticker) request).id);
        } else if (request instanceof TLRPC.TL_messages_saveRecentSticker) {
            return isUnknown(((TLRPC.TL_messages_saveRecentSticker) request).id);
        } else if (request instanceof TLRPC.TL_account_saveMusic) {
            return isUnknown(((TLRPC.TL_account_saveMusic) request).id) || isUnknown(((TLRPC.TL_account_saveMusic) request).after_id);
        } else if (request instanceof TLRPC.TL_messages_reportMusicListen) {
            return isUnknown(((TLRPC.TL_messages_reportMusicListen) request).id);
        } else if (request instanceof TL_account.saveRingtone) {
            return isUnknown(((TL_account.saveRingtone) request).id);
        } else if (request instanceof TLRPC.TL_stickers_addStickerToSet) {
            return isUnknown(((TLRPC.TL_stickers_addStickerToSet) request).sticker);
        } else if (request instanceof TLRPC.TL_stickers_replaceSticker) {
            return isUnknown(((TLRPC.TL_stickers_replaceSticker) request).new_sticker);
        } else if (request instanceof TLRPC.TL_stickers_createStickerSet) {
            for (TLRPC.TL_inputStickerSetItem sticker : ((TLRPC.TL_stickers_createStickerSet) request).stickers) {
                if (isUnknown(sticker)) {
                    return true;
                }
            }
        } else if (request instanceof TLRPC.TL_messages_getAttachedStickers) {
            final TLRPC.InputStickeredMedia media = ((TLRPC.TL_messages_getAttachedStickers) request).media;
            return media instanceof TLRPC.TL_inputStickeredMediaDocument && isUnknown(((TLRPC.TL_inputStickeredMediaDocument) media).id)
                || media instanceof TLRPC.TL_inputStickeredMediaPhoto && isUnknown(((TLRPC.TL_inputStickeredMediaPhoto) media).id);
        } else if (request instanceof TLRPC.TL_photos_updateProfilePhoto) {
            return isUnknown(((TLRPC.TL_photos_updateProfilePhoto) request).id);
        } else if (request instanceof TLRPC.TL_messages_sendMedia) {
            return isUnknown(((TLRPC.TL_messages_sendMedia) request).media);
        } else if (request instanceof TL_ephemeral.TL_sendMessage) {
            return isUnknown(((TL_ephemeral.TL_sendMessage) request).media);
        } else if (request instanceof TLRPC.TL_messages_uploadMedia) {
            return isUnknown(((TLRPC.TL_messages_uploadMedia) request).media);
        } else if (request instanceof TLRPC.TL_messages_editMessage) {
            return isUnknown(((TLRPC.TL_messages_editMessage) request).media);
        } else if (request instanceof TLRPC.TL_messages_saveDraft) {
            return isUnknown(((TLRPC.TL_messages_saveDraft) request).media);
        } else if (request instanceof TLRPC.TL_messages_sendMultiMedia) {
            for (TLRPC.TL_inputSingleMedia single : ((TLRPC.TL_messages_sendMultiMedia) request).multi_media) {
                if (isUnknown(single.media)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isUnknown(TLRPC.InputDocument document) {
        return document != null && document.id != 0 && document.access_hash == 0;
    }

    private static boolean isUnknown(TLRPC.InputPhoto photo) {
        return photo != null && photo.id != 0 && photo.access_hash == 0;
    }

    private static boolean isUnknown(TLRPC.TL_inputStickerSetItem sticker) {
        return sticker != null && isUnknown(sticker.document);
    }

    private static boolean isUnknown(TLRPC.InputMedia media) {
        return media instanceof TLRPC.TL_inputMediaDocument && isUnknown(((TLRPC.TL_inputMediaDocument) media).id)
            || media instanceof TLRPC.TL_inputMediaPhoto && isUnknown(((TLRPC.TL_inputMediaPhoto) media).id);
    }

    static boolean holds(TLObject request, Copies copies) {
        // Of many messages
        if (request instanceof TLRPC.TL_messages_getMessages) {
            final TLRPC.TL_messages_getMessages r = (TLRPC.TL_messages_getMessages) request;
            return all(r.id, r.id = left(r.id, 0, copies));
        } else if (request instanceof TLRPC.TL_channels_getMessages) {
            final TLRPC.TL_channels_getMessages r = (TLRPC.TL_channels_getMessages) request;
            return all(r.id, r.id = left(r.id, dialog(r.channel), copies));
        } else if (request instanceof TLRPC.TL_messages_getMessagesViews) {
            final TLRPC.TL_messages_getMessagesViews r = (TLRPC.TL_messages_getMessagesViews) request;
            return all(r.id, r.id = left(r.id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_getMessagesReactions) {
            final TLRPC.TL_messages_getMessagesReactions r = (TLRPC.TL_messages_getMessagesReactions) request;
            return all(r.id, r.id = left(r.id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_getExtendedMedia) {
            final TLRPC.TL_messages_getExtendedMedia r = (TLRPC.TL_messages_getExtendedMedia) request;
            return all(r.id, r.id = left(r.id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_readMessageContents) {
            final TLRPC.TL_messages_readMessageContents r = (TLRPC.TL_messages_readMessageContents) request;
            return all(r.id, r.id = left(r.id, 0, copies));
        } else if (request instanceof TLRPC.TL_channels_readMessageContents) {
            final TLRPC.TL_channels_readMessageContents r = (TLRPC.TL_channels_readMessageContents) request;
            return all(r.id, r.id = left(r.id, dialog(r.channel), copies));
        } else if (request instanceof TLRPC.TL_reportMessagesDelivery) {
            final TLRPC.TL_reportMessagesDelivery r = (TLRPC.TL_reportMessagesDelivery) request;
            return all(r.id, r.id = left(r.id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_report) {
            final TLRPC.TL_messages_report r = (TLRPC.TL_messages_report) request;
            return all(r.id, r.id = left(r.id, dialog(r.peer), copies));
        }
        // Of many, and the answer is read by its place in the list: whoever asks leaves the copies out
        if (request instanceof TLRPC.TL_getFactCheck) {
            final TLRPC.TL_getFactCheck r = (TLRPC.TL_getFactCheck) request;
            return all(r.msg_id, left(r.msg_id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_translateText) {
            final TLRPC.TL_messages_translateText r = (TLRPC.TL_messages_translateText) request;
            return all(r.id, left(r.id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_translateRichMessage) {
            final TLRPC.TL_messages_translateRichMessage r = (TLRPC.TL_messages_translateRichMessage) request;
            return all(r.id, left(r.id, dialog(r.peer), copies));
        } else if (request instanceof TLRPC.TL_messages_forwardMessages) {
            final TLRPC.TL_messages_forwardMessages r = (TLRPC.TL_messages_forwardMessages) request;
            return all(r.id, left(r.id, dialog(r.from_peer), copies));
        }
        // Of one
        if (request instanceof TLRPC.TL_messages_getOutboxReadDate) {
            final TLRPC.TL_messages_getOutboxReadDate r = (TLRPC.TL_messages_getOutboxReadDate) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getMessageReadParticipants) {
            final TLRPC.TL_messages_getMessageReadParticipants r = (TLRPC.TL_messages_getMessageReadParticipants) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getMessageReactionsList) {
            final TLRPC.TL_messages_getMessageReactionsList r = (TLRPC.TL_messages_getMessageReactionsList) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_sendReaction) {
            final TLRPC.TL_messages_sendReaction r = (TLRPC.TL_messages_sendReaction) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_sendPaidReaction) {
            final TLRPC.TL_messages_sendPaidReaction r = (TLRPC.TL_messages_sendPaidReaction) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_togglePaidReactionPrivacy) {
            final TLRPC.TL_messages_togglePaidReactionPrivacy r = (TLRPC.TL_messages_togglePaidReactionPrivacy) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_reportReaction) {
            final TLRPC.TL_messages_reportReaction r = (TLRPC.TL_messages_reportReaction) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_deleteParticipantReaction) {
            final TLRPC.TL_messages_deleteParticipantReaction r = (TLRPC.TL_messages_deleteParticipantReaction) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getPollResults) {
            final TLRPC.TL_messages_getPollResults r = (TLRPC.TL_messages_getPollResults) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getPollVotes) {
            final TLRPC.TL_messages_getPollVotes r = (TLRPC.TL_messages_getPollVotes) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_sendVote) {
            final TLRPC.TL_messages_sendVote r = (TLRPC.TL_messages_sendVote) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_addPollAnswer) {
            final TLRPC.TL_messages_addPollAnswer r = (TLRPC.TL_messages_addPollAnswer) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_deletePollAnswer) {
            final TLRPC.TL_messages_deletePollAnswer r = (TLRPC.TL_messages_deletePollAnswer) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_toggleTodoCompleted) {
            final TLRPC.TL_messages_toggleTodoCompleted r = (TLRPC.TL_messages_toggleTodoCompleted) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_appendTodoList) {
            final TLRPC.TL_messages_appendTodoList r = (TLRPC.TL_messages_appendTodoList) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_toggleSuggestedPostApproval) {
            final TLRPC.TL_messages_toggleSuggestedPostApproval r = (TLRPC.TL_messages_toggleSuggestedPostApproval) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getMessageEditData) {
            final TLRPC.TL_messages_getMessageEditData r = (TLRPC.TL_messages_getMessageEditData) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_editMessage) {
            final TLRPC.TL_messages_editMessage r = (TLRPC.TL_messages_editMessage) request;
            return r.schedule_date == 0 && r.quick_reply_shortcut_id == 0 && copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_editMessageWidgetData) {
            final TLRPC.TL_messages_editMessageWidgetData r = (TLRPC.TL_messages_editMessageWidgetData) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_getWidgetPublicData) {
            final TLRPC.TL_messages_getWidgetPublicData r = (TLRPC.TL_messages_getWidgetPublicData) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getBotWidgetQueryAnswer) {
            final TLRPC.TL_messages_getBotWidgetQueryAnswer r = (TLRPC.TL_messages_getBotWidgetQueryAnswer) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_getBotCallbackAnswer) {
            final TLRPC.TL_messages_getBotCallbackAnswer r = (TLRPC.TL_messages_getBotCallbackAnswer) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_sendBotRequestedPeer) {
            final TLRPC.TL_messages_sendBotRequestedPeer r = (TLRPC.TL_messages_sendBotRequestedPeer) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_requestUrlAuth) {
            final TLRPC.TL_messages_requestUrlAuth r = (TLRPC.TL_messages_requestUrlAuth) request;
            return r.peer != null && copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_acceptUrlAuth) {
            final TLRPC.TL_messages_acceptUrlAuth r = (TLRPC.TL_messages_acceptUrlAuth) request;
            return r.peer != null && copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_setGameScore) {
            final TLRPC.TL_messages_setGameScore r = (TLRPC.TL_messages_setGameScore) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_getGameHighScores) {
            final TLRPC.TL_messages_getGameHighScores r = (TLRPC.TL_messages_getGameHighScores) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_updatePinnedMessage) {
            final TLRPC.TL_messages_updatePinnedMessage r = (TLRPC.TL_messages_updatePinnedMessage) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_getDiscussionMessage) {
            final TLRPC.TL_messages_getDiscussionMessage r = (TLRPC.TL_messages_getDiscussionMessage) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_forwardMessage) {
            final TLRPC.TL_messages_forwardMessage r = (TLRPC.TL_messages_forwardMessage) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_messages_transcribeAudio) {
            final TLRPC.TL_messages_transcribeAudio r = (TLRPC.TL_messages_transcribeAudio) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_rateTranscribedAudio) {
            final TLRPC.TL_messages_rateTranscribedAudio r = (TLRPC.TL_messages_rateTranscribedAudio) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_summarizeText) {
            final TLRPC.TL_messages_summarizeText r = (TLRPC.TL_messages_summarizeText) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TL_iv.getRichMessage) {
            final TL_iv.getRichMessage r = (TL_iv.getRichMessage) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_editFactCheck) {
            final TLRPC.TL_editFactCheck r = (TLRPC.TL_editFactCheck) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_deleteFactCheck) {
            final TLRPC.TL_deleteFactCheck r = (TLRPC.TL_deleteFactCheck) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_messages_setChatWallPaper) {
            final TLRPC.TL_messages_setChatWallPaper r = (TLRPC.TL_messages_setChatWallPaper) request;
            return copies.has(dialog(r.peer), r.id);
        } else if (request instanceof TLRPC.TL_payments_getGiveawayInfo) {
            final TLRPC.TL_payments_getGiveawayInfo r = (TLRPC.TL_payments_getGiveawayInfo) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_payments_getPaymentReceipt) {
            final TLRPC.TL_payments_getPaymentReceipt r = (TLRPC.TL_payments_getPaymentReceipt) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TLRPC.TL_payments_getPaymentForm) {
            final TLRPC.InputInvoice invoice = ((TLRPC.TL_payments_getPaymentForm) request).invoice;
            return invoice instanceof TLRPC.TL_inputInvoiceMessage
                && copies.has(dialog(((TLRPC.TL_inputInvoiceMessage) invoice).peer), ((TLRPC.TL_inputInvoiceMessage) invoice).msg_id);
        } else if (request instanceof TL_feed.TL_feed_likePost) {
            final TL_feed.TL_feed_likePost r = (TL_feed.TL_feed_likePost) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TL_feed.TL_feed_dislikePost) {
            final TL_feed.TL_feed_dislikePost r = (TL_feed.TL_feed_dislikePost) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TL_stats.TL_statsGetPollStats) {
            final TL_stats.TL_statsGetPollStats r = (TL_stats.TL_statsGetPollStats) request;
            return copies.has(dialog(r.peer), r.msg_id);
        } else if (request instanceof TL_stats.TL_getMessageStats) {
            final TL_stats.TL_getMessageStats r = (TL_stats.TL_getMessageStats) request;
            return copies.has(dialog(r.channel), r.msg_id);
        } else if (request instanceof TL_stats.TL_getMessagePublicForwards) {
            final TL_stats.TL_getMessagePublicForwards r = (TL_stats.TL_getMessagePublicForwards) request;
            return copies.has(dialog(r.channel), r.msg_id);
        } else if (request instanceof TLRPC.TL_channels_exportMessageLink) {
            final TLRPC.TL_channels_exportMessageLink r = (TLRPC.TL_channels_exportMessageLink) request;
            return copies.has(dialog(r.channel), r.id);
        } else if (request instanceof TLRPC.TL_channels_getMessageAuthor) {
            final TLRPC.TL_channels_getMessageAuthor r = (TLRPC.TL_channels_getMessageAuthor) request;
            return copies.has(dialog(r.channel), r.id);
        }
        return false;
    }

    private static long dialog(TLRPC.InputPeer peer) {
        return peer instanceof TLRPC.TL_inputPeerSelf ? SELF : DialogObject.getPeerDialogId(peer);
    }

    private static long dialog(TLRPC.InputChannel channel) {
        return channel == null ? 0 : -channel.channel_id;
    }

    /** The same list when there is no copy in it. */
    private static ArrayList<Integer> left(ArrayList<Integer> ids, long dialogId, Copies copies) {
        ArrayList<Integer> left = ids;
        for (Integer id : ids) {
            if (copies.has(dialogId, id)) {
                if (left == ids) {
                    left = new ArrayList<>(ids);
                }
                left.remove(id);
            }
        }
        return left;
    }

    private static boolean all(ArrayList<Integer> ids, ArrayList<Integer> left) {
        return left.isEmpty() && !ids.isEmpty();
    }
}
