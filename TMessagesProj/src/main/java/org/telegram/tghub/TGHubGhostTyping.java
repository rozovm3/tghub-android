package org.telegram.tghub;

import org.telegram.messenger.DialogObject;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.RequestDelegateTimestamp;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

/**
 * TGHub Ghost Mode, typing: one filter in the network point every Java request goes through
 * ({@code ConnectionsManager.sendRequestInternal}), so no source of a "typing…" style status is
 * missed: typing, recording a voice or video message, uploading media and files, choosing a sticker,
 * playing a game, emoji interactions (all {@code messages.setTyping}) and the secret chats'
 * {@code messages.setEncryptedTyping}. Speaking in a group call is never hidden, nor the Stop
 * button of a bot's streamed answer ({@code sendMessageStopDraftAction}, a user's action).
 */
public final class TGHubGhostTyping {

    private TGHubGhostTyping() {
    }

    /**
     * Whether this request is a hidden status and must not be sent: the chat's "Печатает" exception ("Никогда не
     * отправлять" / "Всегда отправлять"), else "Не отправлять «печатает»".
     */
    public static boolean holds(int account, TLObject request) {
        final long dialogId;
        if (request instanceof TLRPC.TL_messages_setTyping) {
            final TLRPC.TL_messages_setTyping setTyping = (TLRPC.TL_messages_setTyping) request;
            final TLRPC.SendMessageAction action = setTyping.action;
            if (action instanceof TLRPC.TL_speakingInGroupCallAction || action instanceof TLRPC.TL_sendMessageStopDraftAction) {
                return false;
            }
            dialogId = DialogObject.getPeerDialogId(setTyping.peer);
        } else if (request instanceof TLRPC.TL_messages_setEncryptedTyping) {
            final TLRPC.TL_inputEncryptedChat peer = ((TLRPC.TL_messages_setEncryptedTyping) request).peer;
            dialogId = peer != null ? DialogObject.makeEncryptedDialogId(peer.chat_id) : 0;
        } else {
            return false;
        }
        final int exception = TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_TYPING);
        if (exception != TGHubChatExceptions.DEFAULT) {
            return exception == TGHubChatExceptions.NEVER;
        }
        return TGHubGhostMode.getInstance(account).dontSendTyping();
    }

    /**
     * Completes a held request with a local error, as a failed one would complete: the sender
     * ({@code MessagesController.sendTyping}) then forgets it, and sends again once Ghost Mode is off.
     */
    public static void complete(RequestDelegate onComplete, RequestDelegateTimestamp onCompleteTimestamp) {
        final TLRPC.TL_error error = new TLRPC.TL_error();
        error.code = 400;
        error.text = "TGHUB_GHOST_MODE";
        if (onComplete != null) {
            onComplete.run(null, error);
        } else if (onCompleteTimestamp != null) {
            onCompleteTimestamp.run(null, error, 0);
        }
    }
}
