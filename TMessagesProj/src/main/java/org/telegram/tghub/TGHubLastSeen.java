package org.telegram.tghub;

import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_phone;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.tgnet.tl.TL_update;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.MessagePrivateSeenView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Сохранять последний онлайн" (spec docs/spec/read-date-last-seen.md): of people who hide when they were online, the
 * last moment at which they certainly used Telegram, and by what that is known: "был(а) не раньше 23:18". Only from
 * what Telegram sends anyway; nothing is asked for. One record per person I have a private chat with; its time only
 * grows. The time is that of the event, never that of its arrival, so old messages that are loaded now change nothing.
 */
public final class TGHubLastSeen {

    /** Why: these numbers are kept, so they are never given another meaning. */
    static final int MESSAGE = 1, EDIT = 2, REACTION = 3, TYPING = 4, RECORDING = 5, READ = 6, ONLINE = 7, STORY = 8, CALLED = 9, ANSWERED = 10,
        DECLINED = 11, VIDEO_CHAT = 12, JOINED = 13, LEFT = 14, PINNED = 15, THEME = 16, TIMER = 17, SCREENSHOT = 18, PHOTO = 19, NAME = 20,
        EMOJI_STATUS = 21, STORY_VIEW = 22, VOTE = 23, GROUP_READ = 24, GIFT = 25, PAYMENT = 26, GAME = 27;

    /** The person certainly used Telegram at {@code date}. */
    static final class Sign {
        final long userId;
        final int date, reason;
        /** The chat it comes from; 0: not from one, or not known. */
        final long dialogId;

        Sign(long userId, int date, int reason, long dialogId) {
            this.userId = userId;
            this.date = date;
            this.reason = reason;
            this.dialogId = dialogId;
        }
    }

    /** {date, reason} */
    @SuppressWarnings("unchecked")
    private static final Map<Long, int[]>[] maps = new Map[UserConfig.MAX_ACCOUNT_COUNT];

    private TGHubLastSeen() {
    }

    // --- hooks ---

    /** In {@code MessagesController.processUpdates}: what comes while connected. */
    public static void onUpdates(int account, TLRPC.Updates updates) {
        if (!TGHubHistorySettings.saveLastSeen(account)) {
            return;
        }
        try {
            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
            final int arrived = Math.abs(now - updates.date) < TGHubReadDates.FRESH ? updates.date : 0;
            final ArrayList<Sign> signs = new ArrayList<>();
            if (updates instanceof TLRPC.TL_updateShort) {
                ofUpdate(account, signs, updates.update, arrived);
            } else if (updates instanceof TLRPC.TL_updateShortMessage || updates instanceof TLRPC.TL_updateShortChatMessage) {
                ofShort(signs, updates);
            } else if (updates instanceof TLRPC.TL_updates || updates instanceof TLRPC.TL_updatesCombined) {
                for (TLRPC.Update update : updates.updates) {
                    ofUpdate(account, signs, update, arrived);
                }
            }
            save(account, signs);
        } catch (RuntimeException e) {
            FileLog.e(e); // the updates themselves are more important
        }
    }

    /** What was missed: only what has a date of its own. */
    public static void onMissed(int account, List<TLRPC.Update> updates) {
        if (!TGHubHistorySettings.saveLastSeen(account)) {
            return;
        }
        try {
            final ArrayList<Sign> signs = new ArrayList<>();
            for (TLRPC.Update update : updates) {
                ofUpdate(account, signs, update, 0);
            }
            save(account, signs);
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    /** New messages, those that were missed too. */
    public static void onMessages(int account, List<TLRPC.Message> messages) {
        if (!TGHubHistorySettings.saveLastSeen(account)) {
            return;
        }
        try {
            final ArrayList<Sign> signs = new ArrayList<>();
            for (TLRPC.Message message : messages) {
                ofMessage(signs, message);
            }
            save(account, signs);
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    /** A list with dates that Telegram has loaded for the screen: readers, reactions, votes, viewers, participants. */
    public static void onList(int account, List<?> list) {
        if (list == null || list.isEmpty() || !TGHubHistorySettings.saveLastSeen(account)) {
            return;
        }
        try {
            final ArrayList<Sign> signs = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof TLRPC.TL_readParticipantDate) {
                    add(signs, ((TLRPC.TL_readParticipantDate) item).user_id, ((TLRPC.TL_readParticipantDate) item).date, GROUP_READ);
                } else if (item instanceof TLRPC.MessagePeerReaction) {
                    ofReaction(signs, (TLRPC.MessagePeerReaction) item, 0);
                } else if (item instanceof TLRPC.MessagePeerVote) {
                    add(signs, userId(((TLRPC.MessagePeerVote) item).peer), ((TLRPC.MessagePeerVote) item).date, VOTE);
                } else if (item instanceof TL_stories.TL_storyView) {
                    add(signs, ((TL_stories.TL_storyView) item).user_id, ((TL_stories.TL_storyView) item).date, STORY_VIEW);
                } else if (item instanceof TLRPC.GroupCallParticipant) {
                    ofParticipant(signs, (TLRPC.GroupCallParticipant) item);
                } else if (item instanceof TL_stories.PeerStories) {
                    for (TL_stories.StoryItem story : ((TL_stories.PeerStories) item).stories) {
                        add(signs, userId(((TL_stories.PeerStories) item).peer), story.date, STORY);
                    }
                }
            }
            save(account, signs);
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    /** What Telegram has loaded for a person's profile. */
    public static void onProfile(int account, TLRPC.UserFull info) {
        if (info == null || !TGHubHistorySettings.saveLastSeen(account)) {
            return;
        }
        if (info.profile_photo != null) { // not the one I gave the person, and not the public one of those who hide theirs
            final ArrayList<Sign> signs = new ArrayList<>();
            add(signs, info.id, info.profile_photo.date, PHOTO);
            save(account, signs);
        }
        if (info.stories != null) {
            onList(account, Collections.singletonList(info.stories));
        }
    }

    /** Before a person's status is replaced: the last time Telegram named before it was hidden. */
    public static void onStatus(int account, TLRPC.User user, TLRPC.UserStatus status) {
        if (user == null || user.status == null || user.status.expires <= 0 || !isHidden(status) || !TGHubHistorySettings.saveLastSeen(account)) {
            return;
        }
        // "Online" names a time ahead, up to five minutes after the client last said so.
        final int date = user.status instanceof TLRPC.TL_userStatusOnline ? user.status.expires - 5 * 60 : user.status.expires;
        final ArrayList<Sign> signs = new ArrayList<>();
        add(signs, user.id, date, ONLINE);
        save(account, signs, true);
    }

    // --- what is a sign ---

    private static void add(ArrayList<Sign> signs, long userId, int date, int reason) {
        add(signs, userId, date, reason, 0);
    }

    private static void add(ArrayList<Sign> signs, long userId, int date, int reason, long dialogId) {
        if (userId > 0 && date > 0 && reason != 0) {
            signs.add(new Sign(userId, date, reason, dialogId));
        }
    }

    private static long userId(TLRPC.Peer peer) {
        return peer instanceof TLRPC.TL_peerUser ? peer.user_id : 0;
    }

    /** {@code arrived} 0: it is not known when it happened, unless the update says so itself. */
    static void ofUpdate(int account, ArrayList<Sign> signs, TLRPC.Update update, int arrived) {
        if (update instanceof TL_update.TL_updateUserTyping) {
            add(signs, ((TL_update.TL_updateUserTyping) update).user_id, arrived, typing(((TL_update.TL_updateUserTyping) update).action), ((TL_update.TL_updateUserTyping) update).user_id);
        } else if (update instanceof TL_update.TL_updateChatUserTyping) {
            add(signs, userId(((TL_update.TL_updateChatUserTyping) update).from_id), arrived, typing(((TL_update.TL_updateChatUserTyping) update).action), -((TL_update.TL_updateChatUserTyping) update).chat_id);
        } else if (update instanceof TL_update.TL_updateChannelUserTyping) {
            add(signs, userId(((TL_update.TL_updateChannelUserTyping) update).from_id), arrived, typing(((TL_update.TL_updateChannelUserTyping) update).action), -((TL_update.TL_updateChannelUserTyping) update).channel_id);
        } else if (update instanceof TL_update.TL_updateEncryptedChatTyping) {
            ofSecret(account, signs, ((TL_update.TL_updateEncryptedChatTyping) update).chat_id, arrived, TYPING);
        } else if (update instanceof TL_update.TL_updateEncryptedMessagesRead) {
            ofSecret(account, signs, ((TL_update.TL_updateEncryptedMessagesRead) update).chat_id, arrived, READ);
        } else if (update instanceof TL_update.TL_updateReadHistoryOutbox) {
            final long userId = userId(((TL_update.TL_updateReadHistoryOutbox) update).peer);
            add(signs, userId, arrived, READ, userId);
        } else if (update instanceof TL_update.TL_updateEditMessage) {
            ofEdit(signs, ((TL_update.TL_updateEditMessage) update).message);
        } else if (update instanceof TL_update.TL_updateEditChannelMessage) {
            ofEdit(signs, ((TL_update.TL_updateEditChannelMessage) update).message);
        } else if (update instanceof TL_update.TL_updateMessageReactions) {
            final TLRPC.TL_messageReactions reactions = ((TL_update.TL_updateMessageReactions) update).reactions;
            if (reactions != null) {
                for (TLRPC.MessagePeerReaction reaction : reactions.recent_reactions) {
                    ofReaction(signs, reaction, DialogObject.getPeerDialogId(((TL_update.TL_updateMessageReactions) update).peer));
                }
            }
        } else if (update instanceof TL_stories.TL_updateStory) {
            final TL_stories.TL_updateStory story = (TL_stories.TL_updateStory) update;
            if (story.story != null) {
                add(signs, userId(story.peer), story.story.date, STORY);
            }
        } else if (update instanceof TL_update.TL_updatePhoneCall) {
            final TL_phone.PhoneCall call = ((TL_update.TL_updatePhoneCall) update).phone_call;
            if (call instanceof TL_phone.phoneCallRequested) {
                add(signs, call.admin_id, call.date, CALLED);
            }
        } else if (update instanceof TL_update.TL_updateGroupCallParticipants) {
            for (TLRPC.GroupCallParticipant participant : ((TL_update.TL_updateGroupCallParticipants) update).participants) {
                ofParticipant(signs, participant);
            }
        } else if (update instanceof TL_update.TL_updateUserName) {
            add(signs, ((TL_update.TL_updateUserName) update).user_id, arrived, NAME);
        } else if (update instanceof TL_update.TL_updateUserEmojiStatus) {
            final TLRPC.EmojiStatus status = ((TL_update.TL_updateUserEmojiStatus) update).emoji_status;
            if (status != null && !(status instanceof TLRPC.TL_emojiStatusEmpty)) { // it also ends by itself
                add(signs, ((TL_update.TL_updateUserEmojiStatus) update).user_id, arrived, EMOJI_STATUS);
            }
        }
    }

    private static void ofSecret(int account, ArrayList<Sign> signs, int chatId, int arrived, int reason) {
        final TLRPC.EncryptedChat chat = MessagesController.getInstance(account).getEncryptedChat(chatId);
        if (chat != null) {
            add(signs, chat.user_id, arrived, reason, DialogObject.makeEncryptedDialogId(chatId));
        }
    }

    /** A plain text comes without a message around it, and Telegram makes one of it past {@link #onMessages}. */
    private static void ofShort(ArrayList<Sign> signs, TLRPC.Updates updates) {
        if (!updates.out && (updates.fwd_from == null || !updates.fwd_from.imported)) {
            final boolean group = updates instanceof TLRPC.TL_updateShortChatMessage;
            add(signs, group ? updates.from_id : updates.user_id, updates.date, MESSAGE, group ? -updates.chat_id : updates.user_id);
        }
    }

    /** 0 for what a client also sends by itself, such as an upload; {@link #add} leaves it out. */
    private static int typing(TLRPC.SendMessageAction action) {
        if (action instanceof TLRPC.TL_sendMessageTypingAction) {
            return TYPING;
        }
        return action instanceof TLRPC.TL_sendMessageRecordAudioAction || action instanceof TLRPC.TL_sendMessageRecordRoundAction || action instanceof TLRPC.TL_sendMessageRecordVideoAction ? RECORDING : 0;
    }

    private static void ofReaction(ArrayList<Sign> signs, TLRPC.MessagePeerReaction reaction, long dialogId) {
        if (!reaction.dateIsSeen) {
            add(signs, userId(reaction.peer_id), reaction.date, REACTION, dialogId);
        }
    }

    private static void ofParticipant(ArrayList<Sign> signs, TLRPC.GroupCallParticipant participant) {
        if (!participant.left && !participant.self) {
            add(signs, userId(participant.peer), participant.date, VIDEO_CHAT);
        }
    }

    /** Who wrote it himself, by hand: 0 for channels, anonymous admins, bots of a business account, scheduled and automatic ones. */
    private static long author(TLRPC.Message message) {
        if (message == null || message.post || message.from_scheduled || message.offline || message.via_business_bot_id != 0
            || message.fwd_from != null && message.fwd_from.imported) {
            return 0;
        }
        return message.from_id != null ? userId(message.from_id) : message.out ? 0 : userId(message.peer_id);
    }

    static void ofMessage(ArrayList<Sign> signs, TLRPC.Message message) {
        if (message == null || message instanceof TLRPC.TL_messageEmpty || message.id == 0) {
            return;
        }
        final TLRPC.MessageAction action = message.action;
        if (action instanceof TLRPC.TL_messageActionPhoneCall && message.out) {
            final int reason = action.duration > 0 ? ANSWERED : action.reason instanceof TLRPC.TL_phoneCallDiscardReasonBusy ? DECLINED : 0;
            add(signs, userId(message.peer_id), message.date, reason, userId(message.peer_id)); // an unanswered one says nothing
            return;
        }
        final long author = author(message);
        if (author != 0 && !message.out) {
            add(signs, author, message.date, action == null || action instanceof TLRPC.TL_messageActionEmpty ? MESSAGE : ofAction(action, author), MessageObject.getDialogId(message));
        }
    }

    /** What the person did himself; 0 for all else, also what this version does not know. */
    private static int ofAction(TLRPC.MessageAction action, long author) {
        if (action instanceof TLRPC.TL_messageActionPhoneCall || action instanceof TLRPC.TL_messageActionConferenceCall) {
            return CALLED;
        } else if (action instanceof TLRPC.TL_messageActionChatAddUser) {
            return action.users.size() == 1 && action.users.get(0) == author || action.users.isEmpty() && action.user_id == author ? JOINED : 0;
        } else if (action instanceof TLRPC.TL_messageActionChatJoinedByLink || action instanceof TLRPC.TL_messageActionChatJoinedViaCommunity) {
            return JOINED; // not "by request": that is when an admin let the person in
        } else if (action instanceof TLRPC.TL_messageActionChatDeleteUser) {
            return action.user_id == author ? LEFT : 0;
        } else if (action instanceof TLRPC.TL_messageActionPinMessage) {
            return PINNED;
        } else if (action instanceof TLRPC.TL_messageActionSetChatTheme || action instanceof TLRPC.TL_messageActionSetChatWallPaper) {
            return THEME;
        } else if (action instanceof TLRPC.TL_messageActionSetMessagesTTL) {
            return ((TLRPC.TL_messageActionSetMessagesTTL) action).auto_setting_from == 0 ? TIMER : 0; // else set by itself
        } else if (action instanceof TLRPC.TL_messageActionScreenshotTaken) {
            return SCREENSHOT;
        } else if (action instanceof TLRPC.TL_messageEncryptedAction) {
            return action.encryptedAction instanceof TLRPC.TL_decryptedMessageActionScreenshotMessages ? SCREENSHOT
                : action.encryptedAction instanceof TLRPC.TL_decryptedMessageActionSetMessageTTL ? TIMER : 0;
        } else if (action instanceof TLRPC.TL_messageActionStarGift) {
            return ((TLRPC.TL_messageActionStarGift) action).auction_acquired ? 0 : GIFT; // won, whenever the auction ended
        } else if (action instanceof TLRPC.TL_messageActionGiftCode) {
            return ((TLRPC.TL_messageActionGiftCode) action).via_giveaway ? 0 : GIFT;
        } else if (action instanceof TLRPC.TL_messageActionStarGiftUnique || action instanceof TLRPC.TL_messageActionGiftPremium
            || action instanceof TLRPC.TL_messageActionGiftStars || action instanceof TLRPC.TL_messageActionGiftTon) {
            return GIFT;
        } else if (action instanceof TLRPC.TL_messageActionPaymentSent || action instanceof TLRPC.TL_messageActionPaymentSentMe) {
            return action.recurring_used ? 0 : PAYMENT;
        } else if (action instanceof TLRPC.TL_messageActionGramTransfer) {
            return PAYMENT;
        } else if (action instanceof TLRPC.TL_messageActionGameScore) {
            return GAME;
        }
        return 0;
    }

    static void ofEdit(ArrayList<Sign> signs, TLRPC.Message message) {
        final long author = author(message);
        // Edited without the author: a live location, a poll or a list that others change, a message of an inline bot.
        if (author == 0 || message.out || message.edit_hide || message.edit_date <= message.date || message.via_bot_id != 0 || message.action != null
            || message.media instanceof TLRPC.TL_messageMediaGeoLive || message.media instanceof TLRPC.TL_messageMediaPoll
            || message.media instanceof TLRPC.TL_messageMediaToDo || message.media instanceof TLRPC.TL_messageMediaGame) {
            return;
        }
        add(signs, author, message.edit_date, EDIT, MessageObject.getDialogId(message));
    }

    // --- records ---

    private static Map<Long, int[]> map(int account) {
        Map<Long, int[]> map = maps[account];
        if (map == null) {
            synchronized (TGHubLastSeen.class) {
                map = maps[account];
                if (map == null) {
                    map = new ConcurrentHashMap<>();
                    if (UserConfig.getInstance(account).getClientUserId() != 0) {
                        map.putAll(TGHubHistoryStore.getInstance(account).loadLastSeen());
                    }
                    maps[account] = map;
                }
            }
        }
        return map;
    }

    private static void save(int account, List<Sign> signs) {
        save(account, signs, false);
    }

    /** {@code hiding}: the people are only now becoming those who hide it. */
    private static void save(int account, List<Sign> signs, boolean hiding) {
        if (signs.isEmpty()) {
            return;
        }
        final long self = UserConfig.getInstance(account).getClientUserId();
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            if (UserConfig.getInstance(account).getClientUserId() != self || !TGHubHistorySettings.saveLastSeen(account)) {
                return;
            }
            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
            boolean changed = false;
            for (Sign sign : signs) {
                final int[] before = map(account).get(sign.userId);
                // To the minute, as it is shown: typing comes every few seconds.
                if (sign.date > now + TGHubReadDates.FRESH || before != null && sign.date / 60 <= before[0] / 60) {
                    continue;
                }
                if (!TGHubReadDates.isPerson(account, sign.userId) || !hiding && !isHidden(TGHubReadDates.user(account, sign.userId).status) || !hasChat(account, sign)
                    || TGHubChatExceptions.get(account, sign.dialogId, TGHubChatExceptions.KIND_SAVE) == TGHubChatExceptions.NEVER) {
                    continue;
                }
                map(account).put(sign.userId, new int[]{sign.date, sign.reason});
                TGHubHistoryStore.getInstance(account).putLastSeen(sign.userId, sign.date, sign.reason);
                changed = true;
            }
            if (changed) {
                TGHubReadDates.refresh(account);
            }
        });
    }

    /** Whether Telegram gives no time: "recently", "within a week", "within a month", "long ago". */
    static boolean isHidden(TLRPC.UserStatus status) {
        return !(status instanceof TLRPC.TL_userStatusOnline) && !(status instanceof TLRPC.TL_userStatusOffline);
    }

    /** Of the many strangers in groups nothing is kept. Storage queue. */
    private static boolean hasChat(int account, Sign sign) {
        final long userId = sign.userId;
        if (sign.dialogId == userId || DialogObject.isEncryptedDialog(sign.dialogId) || MessagesController.getInstance(account).dialogs_dict.get(userId) != null) {
            return true;
        }
        SQLiteCursor cursor = null;
        try {
            cursor = MessagesStorage.getInstance(account).getDatabase().queryFinalized("SELECT did FROM dialogs WHERE did = " + userId);
            return cursor.next();
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
    }

    static boolean any(int account) {
        return !map(account).isEmpty();
    }

    /** What the database no longer has: read again when needed. */
    static void forget(int account) {
        synchronized (TGHubLastSeen.class) {
            maps[account] = null;
        }
    }

    static void preload(int account) {
        map(account);
    }

    // --- showing ---

    /** The status lines that a tap explains now. UI thread. */
    private static final WeakHashMap<View, Boolean> clickable = new WeakHashMap<>();

    /** {date, reason}, or null where Telegram's own status is shown: it says the time, or speaks of a later one. */
    private static int[] shown(int account, TLRPC.User user) {
        if (user == null || !TGHubHistorySettings.saveLastSeen(account) || !isHidden(user.status) || !TGHubReadDates.isPerson(user)) {
            return null;
        }
        final int[] seen = map(account).get(user.id);
        return seen != null && seen[0] >= ConnectionsManager.getInstance(account).getCurrentTime() - days(user.status) * 86400 ? seen : null;
    }

    /** How long ago at most the person was online by this status. */
    static int days(TLRPC.UserStatus status) {
        return status instanceof TLRPC.TL_userStatusRecently ? 3 : status instanceof TLRPC.TL_userStatusLastWeek ? 7 : status instanceof TLRPC.TL_userStatusLastMonth ? 31 : 10000;
    }

    /** The status in the profile: "был(а) не раньше 26 дек., 23:18", or Telegram's {@code status}. */
    public static String status(int account, TLRPC.User user, boolean online, String status) {
        final int[] seen = online ? null : shown(account, user);
        return seen == null ? status : TGHubStrings.seenNotBefore(TGHubTimes.dayAndTime(seen[0]));
    }

    /**
     * The same in a chat's header, as long as the room beside the call button allows: "был(а) ≈ 23:18", "был(а) ≈ вчера в
     * 23:18", "≈ 26 дек.". A tap tells the rest, and screen readers say it ({@link #setClick}).
     */
    public static String header(int account, TLRPC.User user, boolean online, String status, Paint paint) {
        final int[] seen = online ? null : shown(account, user);
        if (seen == null) {
            return status;
        }
        final String[] forms = headerForms(seen[0]);
        final float room = headerRoom();
        for (String form : forms) {
            if (paint.measureText(form) <= room) {
                return form;
            }
        }
        return forms[forms.length - 1];
    }

    /** The longest first. */
    static String[] headerForms(int date) {
        final String about = TGHubStrings.ABOUT + " ", time = TGHubTimes.shortTime(date), day = TGHubTimes.day(date);
        if (day == null) {
            return new String[]{TGHubStrings.seenAbout(time), about + time};
        } else if (TGHubTimes.isYesterday(date)) {
            final String at = TGHubStrings.yesterdayAt(time), yesterday = TGHubStrings.yesterday();
            return new String[]{TGHubStrings.seenAbout(at), about + at, TGHubStrings.seenAbout(yesterday), about + yesterday};
        }
        return new String[]{TGHubStrings.seenAbout(day), about + day};
    }

    /**
     * For the narrower side of the screen, so that it still fits after a turn: without the margins of the header (52 and 92
     * dp with the call button), the photo and the paddings (70). A tablet's chat has only a part of the screen.
     */
    private static float headerRoom() {
        final int side = Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y);
        return (AndroidUtilities.isTablet() ? Math.min(side, AndroidUtilities.dp(360)) : side) - AndroidUtilities.dp(52 + 92 + 70 + 1);
    }

    /** Says the full line where the header shows the short one; not while it shows something else, as "connecting". */
    private static final class Spoken extends View.AccessibilityDelegate {
        private final String full;

        Spoken(String full) {
            this.full = full;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            final CharSequence text = host instanceof SimpleTextView ? ((SimpleTextView) host).getText() : host instanceof AnimatedTextView ? ((AnimatedTextView) host).getText() : null;
            if (text != null && text.toString().contains(TGHubStrings.ABOUT)) {
                info.setContentDescription(full);
            }
        }
    }

    /**
     * A tap on that status says how it is known, and Telegram's own status; in the profile also without a record, when
     * Telegram gives no time because I hide mine. {@code button}: Telegram would show its "when?" there, which explains
     * the same; with a record it moves into the message, as the line has only one tap. Returns whether the tap is ours.
     */
    public static boolean setClick(View view, BaseFragment fragment, int account, TLRPC.User user, boolean online, boolean profile, boolean button) {
        final int[] seen = online ? null : shown(account, user);
        final boolean mine = user != null && user.status != null && user.status.by_me && isHidden(user.status) && !online && TGHubHistorySettings.saveLastSeen(account);
        if (seen == null && !(profile && mine && !button)) {
            if (clickable.remove(view) != null) {
                view.setOnClickListener(null);
                view.setClickable(false);
                view.setAccessibilityDelegate(null);
            }
            return false;
        }
        final String title = seen == null ? TGHubStrings.youHideYours() : TGHubStrings.seenBy(seen[1]);
        final String telegram = TGHubStrings.telegramSays(LocaleController.formatUserStatus(account, user));
        final String own = seen != null && mine ? telegram + "\n" + TGHubStrings.youHideYours() : telegram;
        final String full = seen != null && !profile ? TGHubStrings.seenNotBefore(TGHubTimes.dayAndTime(seen[0])) : null; // the header has no room for all of it
        final String text = full != null ? full + "\n" + own : own;
        view.setAccessibilityDelegate(full != null ? new Spoken(full) : null);
        clickable.put(view, true);
        view.setOnClickListener(v -> {
            if (button) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.chats_infotip, title, text, LocaleController.getString(R.string.StatusHiddenShow), () ->
                    MessagePrivateSeenView.showSheet(fragment.getContext(), account, user.id, true, null, () -> MessagesController.getInstance(account).reloadUser(user.id), fragment.getResourceProvider())).show();
            } else {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.chats_infotip, title, text).show();
            }
        });
        return true;
    }
}
