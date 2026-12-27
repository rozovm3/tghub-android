package org.telegram.tghub;

import org.telegram.messenger.ChatObject;
import org.telegram.tgnet.TLRPC;

/** "Показывать ID и DC": an ID as Telegram's API or as the Bot API writes it, and the data center of the photo. */
public final class TGHubPeerId {

    /** The Bot API's channels and supergroups: a sum, not "-100" written before the number. */
    private static final long BOT_API_CHANNEL = 1_000_000_000_000L;

    private TGHubPeerId() {
    }

    private static String chat(long id, boolean channel) {
        if (TGHubInterface.idMode() != TGHubInterface.ID_BOT_API) {
            return Long.toString(id);
        }
        return Long.toString(channel ? -(BOT_API_CHANNEL + id) : -id);
    }

    /** People and bots are the same in both forms. */
    public static String of(TLRPC.Peer peer) {
        if (peer instanceof TLRPC.TL_peerUser) {
            return Long.toString(peer.user_id);
        } else if (peer instanceof TLRPC.TL_peerChannel) {
            return chat(peer.channel_id, true);
        } else if (peer instanceof TLRPC.TL_peerChat) {
            return chat(peer.chat_id, false);
        }
        return null;
    }

    // The profile's row

    public static boolean inProfile() {
        return TGHubInterface.idMode() != TGHubInterface.ID_HIDDEN;
    }

    public static String profileId(long userId, TLRPC.Chat chat, long chatId) {
        return userId != 0 ? Long.toString(userId) : chat(chatId, ChatObject.isChannel(chat));
    }

    /** From the photo already known; without one, the ID alone. */
    public static String profileLabel(TLRPC.User user, TLRPC.Chat chat) {
        int dc = 0;
        if (user != null) {
            dc = user.photo != null ? user.photo.dc_id : 0;
        } else if (chat != null) {
            dc = chat.photo != null ? chat.photo.dc_id : 0;
        }
        if (dc <= 0) {
            return "ID";
        }
        final String city = TGHubStrings.dcCity(dc);
        return "ID • DC " + dc + (city == null ? "" : ", " + city);
    }
}
