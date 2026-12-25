package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

/**
 * "Сохранение сообщений" (Settings ▸ TGHub): what the history of deleted and edited messages keeps, per account, as
 * the Ghost Mode settings (spec docs/spec/message-history.md, "Экран"). Defaults as in AyuGram Android.
 */
public final class TGHubHistorySettings {

    /** Chat types of the deleted, edits and retention switches. */
    public static final int CHAT_PRIVATE = 0;
    public static final int CHAT_GROUP = 1;
    public static final int CHAT_CHANNEL = 2;

    /** Chat types of the media switch. */
    public static final int MEDIA_PRIVATE = 0;
    public static final int MEDIA_PRIVATE_GROUP = 1;
    public static final int MEDIA_PUBLIC_GROUP = 2;
    public static final int MEDIA_PRIVATE_CHANNEL = 3;
    public static final int MEDIA_PUBLIC_CHANNEL = 4;

    /** Retention, in days; 0 = always. */
    public static final int[] RETENTION_DAYS = {0, 365, 90, 30, 7};

    /** The deleted mark's choices; the last is the user's own text. */
    public static final String[] DELETED_MARKS = {"", "🧹", "🗑", "✖", "👁‍🗨"};

    private static final String PREFERENCES = "tghub_history";

    private TGHubHistorySettings() {
    }

    /** What is set is on the disk when this returns, also what was only on its way there. */
    static void flush() {
        preferences().edit().commit();
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static String key(int account, String name) {
        return UserConfig.getInstance(account).getClientUserId() + "_" + name;
    }

    private static boolean getBoolean(int account, String name, boolean def) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return def;
        }
        return preferences().getBoolean(key(account, name), def);
    }

    private static void putBoolean(int account, String name, boolean value) {
        if (UserConfig.getInstance(account).getClientUserId() != 0) {
            preferences().edit().putBoolean(key(account, name), value).apply();
            TGHubSync.onSaving(account, name, value ? 1 : 0, value);
        }
    }

    // --- by the names they are kept under, for TGHub Sync ---

    static boolean byName(int account, String name) {
        return getBoolean(account, name, !name.equals("media_" + MEDIA_PUBLIC_GROUP) && !name.equals("media_" + MEDIA_PUBLIC_CHANNEL));
    }

    /** Null: the default again. */
    static void putByName(int account, String name, Boolean value) {
        if (value != null) {
            putBoolean(account, name, value);
        } else if (UserConfig.getInstance(account).getClientUserId() != 0) {
            preferences().edit().remove(key(account, name)).apply();
        }
    }

    // --- switches ---

    public static boolean saveDeleted(int account) {
        return getBoolean(account, "deleted", true);
    }

    public static void setSaveDeleted(int account, boolean value) {
        putBoolean(account, "deleted", value);
    }

    public static boolean saveDeleted(int account, int chatType) {
        return getBoolean(account, "deleted_" + chatType, true);
    }

    public static void setSaveDeleted(int account, int chatType, boolean value) {
        putBoolean(account, "deleted_" + chatType, value);
    }

    public static boolean saveEdits(int account) {
        return getBoolean(account, "edits", true);
    }

    public static void setSaveEdits(int account, boolean value) {
        putBoolean(account, "edits", value);
    }

    public static boolean saveEdits(int account, int chatType) {
        return getBoolean(account, "edits_" + chatType, true);
    }

    public static void setSaveEdits(int account, int chatType, boolean value) {
        putBoolean(account, "edits_" + chatType, value);
    }

    public static boolean saveMedia(int account) {
        return getBoolean(account, "media", true);
    }

    public static void setSaveMedia(int account, boolean value) {
        putBoolean(account, "media", value);
    }

    public static boolean saveMedia(int account, int mediaType) {
        return getBoolean(account, "media_" + mediaType, mediaType != MEDIA_PUBLIC_GROUP && mediaType != MEDIA_PUBLIC_CHANNEL);
    }

    public static void setSaveMedia(int account, int mediaType, boolean value) {
        putBoolean(account, "media_" + mediaType, value);
    }

    public static boolean saveFormatting(int account) {
        return getBoolean(account, "formatting", true);
    }

    public static void setSaveFormatting(int account, boolean value) {
        putBoolean(account, "formatting", value);
    }

    public static boolean saveReactions(int account) {
        return getBoolean(account, "reactions", true);
    }

    public static void setSaveReactions(int account, boolean value) {
        putBoolean(account, "reactions", value);
    }

    public static boolean saveInBots(int account) {
        return getBoolean(account, "bots", true);
    }

    public static void setSaveInBots(int account, boolean value) {
        putBoolean(account, "bots", value);
    }

    public static boolean translucentDeleted(int account) {
        return getBoolean(account, "translucent", false);
    }

    public static void setTranslucentDeleted(int account, boolean value) {
        putBoolean(account, "translucent", value);
    }

    public static boolean iconsInsteadOfMarks(int account) {
        return getBoolean(account, "icons", true);
    }

    public static void setIconsInsteadOfMarks(int account, boolean value) {
        putBoolean(account, "icons", value);
    }

    // --- marks ---

    /** The mark next to a deleted message's time: "" for none. */
    public static String deletedMark(int account) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return DELETED_MARKS[1];
        }
        return preferences().getString(key(account, "deletedMark"), DELETED_MARKS[1]);
    }

    public static void setDeletedMark(int account, String value) {
        if (UserConfig.getInstance(account).getClientUserId() != 0) {
            preferences().edit().putString(key(account, "deletedMark"), value == null ? "" : value).apply();
        }
    }

    /** The edited mark in place of Telegram's own; null for Telegram's. */
    public static String editedMark(int account) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return null;
        }
        final String value = preferences().getString(key(account, "editedMark"), null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static void setEditedMark(int account, String value) {
        if (UserConfig.getInstance(account).getClientUserId() != 0) {
            preferences().edit().putString(key(account, "editedMark"), value == null ? "" : value).apply();
        }
    }

    // --- retention ---

    /** Days that saved data of this chat type is kept; 0 = always. */
    public static int retentionDays(int account, int chatType) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) {
            return 0;
        }
        return preferences().getInt(key(account, "retention_" + chatType), 0);
    }

    public static void setRetentionDays(int account, int chatType, int days) {
        if (UserConfig.getInstance(account).getClientUserId() != 0) {
            final int before = retentionDays(account, chatType);
            preferences().edit().putInt(key(account, "retention_" + chatType), days).apply();
            TGHubSync.onSaving(account, "retention_" + chatType, days, before != 0 && (days == 0 || days > before));
        }
    }

    // --- chat types ---

    /** {@link #CHAT_PRIVATE}, {@link #CHAT_GROUP} or {@link #CHAT_CHANNEL}. */
    public static int chatType(int account, long dialogId) {
        if (dialogId >= 0 || DialogObject.isEncryptedDialog(dialogId)) {
            return CHAT_PRIVATE;
        }
        final TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        return ChatObject.isChannelAndNotMegaGroup(chat) ? CHAT_CHANNEL : CHAT_GROUP;
    }

    /** The media switch's chat type. */
    public static int mediaType(int account, long dialogId) {
        if (dialogId >= 0 || DialogObject.isEncryptedDialog(dialogId)) {
            return MEDIA_PRIVATE;
        }
        final TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        final boolean isPublic = chat != null && ChatObject.isPublic(chat);
        if (ChatObject.isChannelAndNotMegaGroup(chat)) {
            return isPublic ? MEDIA_PUBLIC_CHANNEL : MEDIA_PRIVATE_CHANNEL;
        }
        return isPublic ? MEDIA_PUBLIC_GROUP : MEDIA_PRIVATE_GROUP;
    }

    /** Whether the chat is with a bot (saved only with "Сохранять в чатах с ботами"). */
    public static boolean isBot(int account, long dialogId) {
        if (dialogId <= 0) {
            return false;
        }
        final TLRPC.User user = MessagesController.getInstance(account).getUser(dialogId);
        return user != null && user.bot;
    }

    /** Whether deleted messages of this chat are kept: the chat's "Сохранение" exception first, then the settings. */
    public static boolean keepsDeleted(int account, long dialogId) {
        final int exception = TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_SAVE);
        if (exception != TGHubChatExceptions.DEFAULT) {
            return exception == TGHubChatExceptions.ALWAYS;
        }
        return saveDeleted(account) && saveDeleted(account, chatType(account, dialogId))
            && (!isBot(account, dialogId) || saveInBots(account));
    }

    /** Whether earlier versions of edited messages of this chat are kept: the exception first, then the settings. */
    public static boolean keepsEdits(int account, long dialogId) {
        final int exception = TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_SAVE);
        if (exception != TGHubChatExceptions.DEFAULT) {
            return exception == TGHubChatExceptions.ALWAYS;
        }
        return saveEdits(account) && saveEdits(account, chatType(account, dialogId))
            && (!isBot(account, dialogId) || saveInBots(account));
    }

    /**
     * Whether downloaded media of this chat's deleted or edited messages is copied. "Всегда сохранять" needs only
     * "Сохранять медиа", not the chat's media type. ("Не сохранять" saves nothing; the user's own "Оставить у себя"
     * there copies media as by default.)
     */
    public static boolean keepsMedia(int account, long dialogId) {
        if (TGHubChatExceptions.get(account, dialogId, TGHubChatExceptions.KIND_SAVE) == TGHubChatExceptions.ALWAYS) {
            return saveMedia(account);
        }
        return saveMedia(account) && saveMedia(account, mediaType(account, dialogId));
    }

    /** Whether deleted messages may be kept in any chat: the switch, or a chat's "Всегда сохранять". */
    public static boolean saveDeletedAnywhere(int account) {
        return saveDeleted(account) || TGHubChatExceptions.any(account, TGHubChatExceptions.KIND_SAVE, TGHubChatExceptions.ALWAYS);
    }

    /** Whether edits may be kept in any chat. */
    public static boolean saveEditsAnywhere(int account) {
        return saveEdits(account) || TGHubChatExceptions.any(account, TGHubChatExceptions.KIND_SAVE, TGHubChatExceptions.ALWAYS);
    }
}
