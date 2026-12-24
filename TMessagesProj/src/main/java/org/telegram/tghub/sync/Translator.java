package org.telegram.tghub.sync;

import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;

/**
 * Between Telegram's {@link TLRPC.Message}, as the history keeps it, and the records of TGHub Sync. Pure functions: no
 * database, no settings, no account. What this client does not have stays empty, never made up; ids and references of
 * Telegram's files do not travel, so a message that comes gets ids of its own that no request can use.
 */
public final class Translator {

    /** Telegram's own mark of "never ask a server for this". */
    public static final int NOWHERE = Integer.MIN_VALUE;
    /** View once, as Telegram writes it. */
    private static final int ONCE = 0x7FFFFFFF;

    private static final long SERVICE = 777000, CODES = 489000, BOT_FATHER = 93372553;

    /** Numbers for a file that Telegram's servers do not know. */
    public interface Ids {
        int local();

        long random();
    }

    private Translator() {
    }

    // --- chats ---

    public static Records.Peer peer(TLRPC.Peer peer) {
        if (peer == null) {
            return null;
        } else if (peer.channel_id != 0) {
            return new Records.Peer(Records.CHANNEL, peer.channel_id);
        } else if (peer.chat_id != 0) {
            return new Records.Peer(Records.GROUP, peer.chat_id);
        }
        return peer.user_id != 0 ? new Records.Peer(Records.USER, peer.user_id) : null;
    }

    public static TLRPC.Peer peer(Records.Peer peer) {
        final TLRPC.Peer result;
        if (peer == null) {
            return null;
        } else if (peer.kind == Records.CHANNEL) {
            result = new TLRPC.TL_peerChannel();
            result.channel_id = peer.id;
        } else if (peer.kind == Records.GROUP) {
            result = new TLRPC.TL_peerChat();
            result.chat_id = peer.id;
        } else {
            result = new TLRPC.TL_peerUser();
            result.user_id = peer.id;
        }
        return result;
    }

    /** 0 if it cannot be a chat of Telegram's. */
    public static long dialogId(Records.Peer peer) {
        if (peer.id <= 0 || peer.id >= 1L << 52) {
            return 0;
        }
        return peer.kind == Records.USER ? peer.id : -peer.id;
    }

    /** Whether the messages of a chat go to the other devices at all: not codes, not one's own notes, not secret chats. */
    public static boolean travels(long dialogId, long self) {
        return dialogId != 0 && dialogId > -(1L << 52) && dialogId < 1L << 52
            && dialogId != self && dialogId != SERVICE && dialogId != CODES && dialogId != BOT_FATHER;
    }

    public static Records.MsgKey key(TLRPC.Message message) {
        final Records.Peer peer = peer(message.peer_id);
        return peer == null || message.id <= 0 || message.date <= 0 ? null : new Records.MsgKey(peer, message.date, message.id);
    }

    // --- there ---

    /** A saved message; flags: the facts this client keeps beside it. Null if it has no name that all devices share. */
    public static Records.Copy copy(TLRPC.Message message, int captured, int flags) {
        final Records.MsgKey key = key(message);
        if (key == null) {
            return null;
        }
        if (message.out) {
            flags |= Records.OUTGOING;
        }
        if (message.post) {
            flags |= Records.POST;
        }
        if (message.noforwards) {
            flags |= Records.NO_FORWARDS;
        }
        if (message.media != null && message.media.ttl_seconds != 0) {
            flags |= Records.SELF_DESTRUCT;
        }
        return new Records.Copy(key, captured, flags, content(message));
    }

    /** A replaced version. Its date is its own: when it was sent or last edited, not when it was replaced. */
    public static Records.Version version(TLRPC.Message message, int captured) {
        final Records.MsgKey key = key(message);
        return key == null ? null : new Records.Version(key, versionDate(message), captured, text(message.message, message.entities), media(message));
    }

    public static int versionDate(TLRPC.Message message) {
        return message.edit_date > 0 ? message.edit_date : message.date;
    }

    public static Records.VersionKey versionKey(TLRPC.Message message) {
        final Records.MsgKey key = key(message);
        return key == null ? null : Records.VersionKey.of(key, versionDate(message), text(message.message, null).text);
    }

    private static Records.Content content(TLRPC.Message message) {
        final Records.Content content = new Records.Content();
        content.from = peer(message.from_id);
        if (content.from == null && !message.out && !message.post && message.peer_id.user_id != 0) {
            content.from = peer(message.peer_id); // in a private chat Telegram leaves out what is clear
        }
        content.edited = message.edit_date > 0 && !message.edit_hide ? (Long) (long) message.edit_date : null;
        content.group = message.grouped_id != 0 ? message.grouped_id : null;
        content.author = notEmpty(message.post_author);
        content.viaBot = message.via_bot_id != 0 ? message.via_bot_id : null;
        content.text = text(message.message, message.entities);
        content.media = media(message);
        content.described = described(message.media, content.media);
        content.views = message.views > 0 ? (Long) (long) message.views : null;
        reply(message.reply_to, content);
        if (message.fwd_from != null) {
            final TLRPC.MessageFwdHeader forward = message.fwd_from;
            content.forward = new Records.Forward(peer(forward.from_id), notEmpty(forward.from_name), Math.max(0, forward.date),
                forward.channel_post > 0 ? (Long) (long) forward.channel_post : null, notEmpty(forward.post_author));
        }
        if (message.reactions != null) {
            for (TLRPC.ReactionCount count : message.reactions.results) {
                if (count.count <= 0) {
                    continue;
                }
                if (count.reaction instanceof TLRPC.TL_reactionEmoji) {
                    content.reactions.add(Records.Reaction.emoji(((TLRPC.TL_reactionEmoji) count.reaction).emoticon, count.count));
                } else if (count.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                    content.reactions.add(Records.Reaction.custom(((TLRPC.TL_reactionCustomEmoji) count.reaction).document_id, count.count));
                } else if (count.reaction instanceof TLRPC.TL_reactionPaid) {
                    content.reactions.add(Records.Reaction.star(count.count));
                }
            }
        }
        return content;
    }

    private static void reply(TLRPC.MessageReplyHeader reply, Records.Content content) {
        if (reply == null) {
            return;
        }
        int id = reply.reply_to_msg_id;
        if (reply.forum_topic) {
            final int topic = reply.reply_to_top_id != 0 ? reply.reply_to_top_id : reply.reply_to_msg_id;
            if (topic > 0) {
                content.topic = (long) topic;
            }
            if (reply.reply_to_top_id == 0) {
                id = 0; // it only says which topic
            }
        }
        final Records.Text quote = notEmpty(reply.quote_text) == null ? null : text(reply.quote_text, reply.quote_entities);
        if (id > 0 || quote != null) {
            content.reply = new Records.Reply(peer(reply.reply_to_peer_id), id > 0 ? (Long) (long) id : null, quote);
        }
    }

    static Records.Text text(String text, List<TLRPC.MessageEntity> entities) {
        final ArrayList<Records.Entity> result = new ArrayList<>();
        if (entities != null) {
            for (TLRPC.MessageEntity entity : entities) {
                final Records.Entity translated = entity(entity);
                if (translated != null) {
                    result.add(translated);
                }
            }
        }
        return new Records.Text(text == null ? "" : text, result);
    }

    private static Records.Entity entity(TLRPC.MessageEntity entity) {
        final int kind;
        Long id = null;
        String text = null;
        if (entity instanceof TLRPC.TL_messageEntityMention) {
            kind = Records.MENTION;
        } else if (entity instanceof TLRPC.TL_messageEntityHashtag) {
            kind = Records.HASHTAG;
        } else if (entity instanceof TLRPC.TL_messageEntityBotCommand) {
            kind = Records.BOT_COMMAND;
        } else if (entity instanceof TLRPC.TL_messageEntityUrl) {
            kind = Records.URL;
        } else if (entity instanceof TLRPC.TL_messageEntityEmail) {
            kind = Records.EMAIL;
        } else if (entity instanceof TLRPC.TL_messageEntityBold) {
            kind = Records.BOLD;
        } else if (entity instanceof TLRPC.TL_messageEntityItalic) {
            kind = Records.ITALIC;
        } else if (entity instanceof TLRPC.TL_messageEntityCode) {
            kind = Records.CODE;
        } else if (entity instanceof TLRPC.TL_messageEntityPre) {
            kind = Records.PRE;
            text = notEmpty(entity.language);
        } else if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
            kind = Records.TEXT_URL;
            text = entity.url == null ? "" : entity.url;
        } else if (entity instanceof TLRPC.TL_messageEntityMentionName) {
            kind = Records.MENTION_NAME;
            id = ((TLRPC.TL_messageEntityMentionName) entity).user_id;
        } else if (entity instanceof TLRPC.TL_messageEntityPhone) {
            kind = Records.PHONE;
        } else if (entity instanceof TLRPC.TL_messageEntityStrike) {
            kind = Records.STRIKE;
        } else if (entity instanceof TLRPC.TL_messageEntityBlockquote) {
            kind = Records.BLOCKQUOTE;
            id = entity.collapsed ? 1L : null;
        } else if (entity instanceof TLRPC.TL_messageEntityUnderline) {
            kind = Records.UNDERLINE;
        } else if (entity instanceof TLRPC.TL_messageEntityBankCard) {
            kind = Records.BANK_CARD;
        } else if (entity instanceof TLRPC.TL_messageEntitySpoiler) {
            kind = Records.SPOILER;
        } else if (entity instanceof TLRPC.TL_messageEntityCustomEmoji) {
            kind = Records.CUSTOM_EMOJI;
            id = ((TLRPC.TL_messageEntityCustomEmoji) entity).document_id;
        } else if (entity instanceof TLRPC.TL_messageEntityFormattedDate) {
            final TLRPC.TL_messageEntityFormattedDate date = (TLRPC.TL_messageEntityFormattedDate) entity;
            kind = Records.FORMATTED_DATE;
            id = date.date & 0xffffffffL;
            text = Integer.toString((date.relative ? 1 : 0) | (date.short_time ? 2 : 0) | (date.long_time ? 4 : 0) | (date.short_date ? 8 : 0)
                | (date.long_date ? 16 : 0) | (date.day_of_week ? 32 : 0));
        } else if (entity instanceof TLRPC.TL_messageEntityTonAddress) {
            kind = Records.TON_ADDRESS;
        } else if (entity instanceof TLRPC.TL_messageEntityCashtag) {
            kind = Records.CASHTAG;
        } else {
            return null;
        }
        return new Records.Entity(entity.offset, entity.length, kind, id, text);
    }

    private static TLRPC.MessageEntity entity(Records.Entity entity) {
        final TLRPC.MessageEntity result;
        switch (entity.kind) {
            case Records.MENTION:
                result = new TLRPC.TL_messageEntityMention();
                break;
            case Records.HASHTAG:
                result = new TLRPC.TL_messageEntityHashtag();
                break;
            case Records.BOT_COMMAND:
                result = new TLRPC.TL_messageEntityBotCommand();
                break;
            case Records.URL:
                result = new TLRPC.TL_messageEntityUrl();
                break;
            case Records.EMAIL:
                result = new TLRPC.TL_messageEntityEmail();
                break;
            case Records.BOLD:
                result = new TLRPC.TL_messageEntityBold();
                break;
            case Records.ITALIC:
                result = new TLRPC.TL_messageEntityItalic();
                break;
            case Records.CODE:
                result = new TLRPC.TL_messageEntityCode();
                break;
            case Records.PRE:
                result = new TLRPC.TL_messageEntityPre();
                result.language = entity.text == null ? "" : entity.text;
                break;
            case Records.TEXT_URL:
                if (entity.text == null || Link.looksLike(entity.text) || entity.text.startsWith(LOAD)) {
                    return null; // those addresses are this client's own
                }
                result = new TLRPC.TL_messageEntityTextUrl();
                result.url = entity.text;
                break;
            case Records.MENTION_NAME:
                if (entity.id == null) {
                    return null;
                }
                final TLRPC.TL_messageEntityMentionName mention = new TLRPC.TL_messageEntityMentionName();
                mention.user_id = entity.id;
                result = mention;
                break;
            case Records.PHONE:
                result = new TLRPC.TL_messageEntityPhone();
                break;
            case Records.STRIKE:
                result = new TLRPC.TL_messageEntityStrike();
                break;
            case Records.BLOCKQUOTE:
                result = new TLRPC.TL_messageEntityBlockquote();
                result.collapsed = entity.id != null && entity.id == 1;
                break;
            case Records.UNDERLINE:
                result = new TLRPC.TL_messageEntityUnderline();
                break;
            case Records.BANK_CARD:
                result = new TLRPC.TL_messageEntityBankCard();
                break;
            case Records.SPOILER:
                result = new TLRPC.TL_messageEntitySpoiler();
                break;
            case Records.CUSTOM_EMOJI:
                if (entity.id == null) {
                    return null;
                }
                final TLRPC.TL_messageEntityCustomEmoji emoji = new TLRPC.TL_messageEntityCustomEmoji();
                emoji.document_id = entity.id;
                result = emoji;
                break;
            case Records.FORMATTED_DATE:
                if (entity.id == null || entity.id < 0 || entity.id > Integer.MAX_VALUE || entity.text == null || !entity.text.matches("[0-9]{1,2}")) {
                    return null;
                }
                final TLRPC.TL_messageEntityFormattedDate date = new TLRPC.TL_messageEntityFormattedDate();
                date.date = (int) (long) entity.id;
                date.flags = Integer.parseInt(entity.text) & 63;
                date.applyFlags();
                result = date;
                break;
            case Records.TON_ADDRESS:
                result = new TLRPC.TL_messageEntityTonAddress();
                break;
            case Records.CASHTAG:
                result = new TLRPC.TL_messageEntityCashtag();
                break;
            default:
                return null;
        }
        result.offset = entity.offset;
        result.length = entity.length;
        return result;
    }

    static ArrayList<TLRPC.MessageEntity> entities(Records.Text text, int shift) {
        final ArrayList<TLRPC.MessageEntity> result = new ArrayList<>();
        for (Records.Entity entity : text.entities) {
            final TLRPC.MessageEntity translated = entity(entity);
            if (translated != null) {
                translated.offset += shift;
                result.add(translated);
            }
        }
        return result;
    }

    // --- media ---

    /** What the message's file is, or null if it has none. */
    public static Records.Media media(TLRPC.Message message) {
        final TLRPC.MessageMedia from = message.media;
        if (from == null) {
            return null;
        }
        if (from instanceof TLRPC.TL_messageMediaPhoto && from.photo != null && !from.photo.sizes.isEmpty()) {
            final Records.Media media = new Records.Media();
            media.kind = Records.PHOTO;
            media.spoiler = from.spoiler;
            for (TLRPC.PhotoSize size : from.photo.sizes) {
                if (size instanceof TLRPC.TL_photoStrippedSize) {
                    media.preview = small(size.bytes);
                } else if (size.w > 0 && size.h > 0 && (media.width == null || (long) size.w * size.h > media.width * media.height)) {
                    media.width = (long) size.w;
                    media.height = (long) size.h;
                    media.size = Math.max(0, size.size);
                }
            }
            return media;
        }
        if (!(from instanceof TLRPC.TL_messageMediaDocument) || from.document == null) {
            return null;
        }
        final TLRPC.Document document = from.document;
        final Records.Media media = new Records.Media();
        media.spoiler = from.spoiler;
        media.size = Math.max(0, document.size);
        media.mime = notEmpty(document.mime_type);
        boolean video = false, round = false, animated = false, audio = false, voice = false, sticker = false;
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeSticker || attribute instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                sticker = true;
            } else if (attribute instanceof TLRPC.TL_documentAttributeAnimated) {
                animated = true;
            } else if (attribute instanceof TLRPC.TL_documentAttributeVideo) {
                video = true;
                round = attribute.round_message;
                size(media, attribute.w, attribute.h);
                duration(media, attribute.duration);
            } else if (attribute instanceof TLRPC.TL_documentAttributeImageSize) {
                size(media, attribute.w, attribute.h);
            } else if (attribute instanceof TLRPC.TL_documentAttributeAudio) {
                audio = true;
                voice = attribute.voice;
                duration(media, attribute.duration);
                media.title = notEmpty(attribute.title);
                media.performer = notEmpty(attribute.performer);
                media.waveform = small(attribute.waveform);
            } else if (attribute instanceof TLRPC.TL_documentAttributeFilename) {
                media.name = notEmpty(attribute.file_name);
            }
        }
        media.kind = sticker ? Records.STICKER : voice ? Records.VOICE : round ? Records.ROUND
            : animated || "image/gif".equals(document.mime_type) ? Records.GIF : video ? Records.VIDEO : audio ? Records.MUSIC : Records.FILE;
        for (TLRPC.PhotoSize size : document.thumbs) {
            if (size instanceof TLRPC.TL_photoStrippedSize) {
                media.preview = small(size.bytes);
            }
        }
        return media;
    }

    private static void size(Records.Media media, int width, int height) {
        if (width > 0 && height > 0) {
            media.width = (long) width;
            media.height = (long) height;
        }
    }

    private static void duration(Records.Media media, double seconds) {
        if (seconds > 0 && seconds < 1e9) {
            media.durationMs = Math.round(seconds * 1000);
        }
    }

    private static byte[] small(byte[] bytes) {
        return bytes == null || bytes.length == 0 || bytes.length > Records.MAX_PREVIEW ? null : bytes;
    }

    /** In words, without any language: what has no file and no text. */
    private static String described(TLRPC.MessageMedia media, Records.Media file) {
        if (file != null) {
            if (file.kind == Records.STICKER) {
                for (TLRPC.DocumentAttribute attribute : media.document.attributes) {
                    if (attribute instanceof TLRPC.TL_documentAttributeSticker && notEmpty(attribute.alt) != null) {
                        return attribute.alt;
                    }
                }
            }
            return null;
        }
        if (media instanceof TLRPC.TL_messageMediaPoll) {
            final TLRPC.Poll poll = ((TLRPC.TL_messageMediaPoll) media).poll;
            if (poll == null) {
                return null;
            }
            final StringBuilder text = new StringBuilder("📊 ").append(plain(poll.question));
            for (TLRPC.PollAnswer answer : poll.answers) {
                text.append("\n• ").append(plain(answer.text));
            }
            return text.toString();
        } else if (media instanceof TLRPC.TL_messageMediaToDo) {
            final TLRPC.TodoList todo = ((TLRPC.TL_messageMediaToDo) media).todo;
            if (todo == null) {
                return null;
            }
            final StringBuilder text = new StringBuilder("☑️ ").append(plain(todo.title));
            for (TLRPC.TodoItem item : todo.list) {
                text.append("\n• ").append(plain(item.title));
            }
            return text.toString();
        } else if (media instanceof TLRPC.TL_messageMediaContact) {
            return "👤 " + join(" ", media.first_name, media.last_name) + (notEmpty(media.phone_number) == null ? "" : "\n" + media.phone_number);
        } else if (media instanceof TLRPC.TL_messageMediaVenue) {
            return "📍 " + join("\n", media.title, media.address, place(media.geo));
        } else if (media instanceof TLRPC.TL_messageMediaGeo || media instanceof TLRPC.TL_messageMediaGeoLive) {
            final String place = place(media.geo);
            return place == null ? null : "📍 " + place;
        } else if (media instanceof TLRPC.TL_messageMediaDice) {
            final TLRPC.TL_messageMediaDice dice = (TLRPC.TL_messageMediaDice) media;
            return (notEmpty(dice.emoticon) == null ? "🎲" : dice.emoticon) + " " + dice.value;
        } else if (media instanceof TLRPC.TL_messageMediaGame && media.game != null) {
            return "🎮 " + join("\n", media.game.title);
        } else if (media instanceof TLRPC.TL_messageMediaInvoice) {
            return "🧾 " + join("\n", media.title, media.description);
        }
        return null;
    }

    private static String plain(TLRPC.TL_textWithEntities text) {
        return text == null || text.text == null ? "" : text.text;
    }

    private static String place(TLRPC.GeoPoint geo) {
        return geo == null || geo instanceof TLRPC.TL_geoPointEmpty ? null : String.format(java.util.Locale.ROOT, "%.5f, %.5f", geo.lat, geo._long);
    }

    private static String join(String with, String... parts) {
        final StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (notEmpty(part) != null) {
                result.append(result.length() == 0 ? "" : with).append(part);
            }
        }
        return result.toString();
    }

    private static String notEmpty(String text) {
        return text == null || text.isEmpty() ? null : text;
    }

    // --- back ---

    /** The address of the line "tap to load" in a message whose file is on the server; only this client understands it. */
    public static final String LOAD = "tghub-sync-file:";

    /** The message of a copy that came from another device, as if Telegram had sent it to this one. */
    public static TLRPC.Message message(Records.Copy copy, long self, Ids ids) {
        final Records.Content content = copy.content;
        final TLRPC.TL_message message = base(copy.key, content.text, content.described, content.media);
        message.out = (copy.flags & Records.OUTGOING) != 0;
        message.post = (copy.flags & Records.POST) != 0;
        message.noforwards = (copy.flags & Records.NO_FORWARDS) != 0;
        message.from_id = peer(content.from);
        if (message.from_id == null && copy.key.peer.kind == Records.USER) {
            message.from_id = message.out ? peer(new Records.Peer(Records.USER, self)) : peer(copy.key.peer);
        }
        if (message.from_id != null) {
            message.flags |= 256;
        }
        if (content.edited != null) {
            message.edit_date = date(content.edited);
            message.flags |= 32768;
        }
        if (content.author != null) {
            message.post_author = content.author;
            message.flags |= 65536;
        }
        if (content.group != null) {
            message.grouped_id = content.group;
            message.flags |= 131072;
        }
        if (content.viaBot != null) {
            message.via_bot_id = content.viaBot;
            message.flags |= 2048;
        }
        if (content.views != null) {
            message.views = date(content.views);
            message.flags |= 1024;
        }
        if (content.forward != null) {
            message.fwd_from = forward(content.forward);
            message.flags |= 4;
        }
        if (content.reply != null || content.topic != null) {
            message.reply_to = reply(content);
            message.flags |= 8;
        }
        if (!content.reactions.isEmpty()) {
            message.reactions = reactions(content.reactions);
            message.flags |= 1 << 20;
        }
        media(message, content.media, (copy.flags & Records.SELF_DESTRUCT) != 0, ids);
        return message;
    }

    public static TLRPC.Message message(Records.Version version, boolean out, Ids ids) {
        final TLRPC.TL_message message = base(version.message, version.text, null, version.media);
        message.out = out;
        if (version.date != version.message.date) {
            message.edit_date = version.date;
            message.flags |= 32768;
        }
        message.from_id = null;
        media(message, version.media, false, ids);
        return message;
    }

    /** What stands in the message in place of a medium that has no file; null if nothing. */
    public static String words(Records.Copy copy) {
        return words(copy.content.described, copy.content.media);
    }

    private static String words(String described, Records.Media media) {
        return described != null ? described : media != null && media.kind == Records.STICKER ? "🖼" : null;
    }

    /** Puts {@link #words} before the text. */
    public static void prepend(TLRPC.Message message, String words) {
        if (words != null) {
            shift(message, words.length() + 1);
            message.message = message.message.isEmpty() ? words : words + "\n" + message.message;
        }
    }

    /** Takes them off again: they are no text of the message's. */
    public static void takeOff(TLRPC.Message message, String words) {
        final String text = plain(message.message, words);
        shift(message, text.length() - message.message.length());
        message.message = text;
    }

    public static String plain(String text, String words) {
        return words == null ? text : text.equals(words) ? "" : text.startsWith(words + "\n") ? text.substring(words.length() + 1) : text;
    }

    private static void shift(TLRPC.Message message, int by) {
        for (TLRPC.MessageEntity entity : message.entities) {
            entity.offset += by;
        }
    }

    private static TLRPC.TL_message base(Records.MsgKey key, Records.Text text, String described, Records.Media media) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = key.id;
        message.date = key.date;
        message.peer_id = peer(key.peer);
        message.dialog_id = dialogId(key.peer);
        message.message = text.text;
        message.entities = entities(text, 0);
        prepend(message, words(described, media));
        if (!message.entities.isEmpty()) {
            message.flags |= 128;
        }
        return message;
    }

    private static int date(long value) {
        return (int) Math.min(value, Integer.MAX_VALUE);
    }

    private static TLRPC.MessageFwdHeader forward(Records.Forward forward) {
        final TLRPC.TL_messageFwdHeader result = new TLRPC.TL_messageFwdHeader();
        result.date = forward.date;
        if (forward.from != null) {
            result.from_id = peer(forward.from);
            result.flags |= 1;
        }
        if (forward.name != null) {
            result.from_name = forward.name;
            result.flags |= 32;
        }
        if (forward.id != null) {
            result.channel_post = date(forward.id);
            result.flags |= 4;
        }
        if (forward.author != null) {
            result.post_author = forward.author;
            result.flags |= 8;
        }
        return result;
    }

    private static TLRPC.MessageReplyHeader reply(Records.Content content) {
        final TLRPC.TL_messageReplyHeader result = new TLRPC.TL_messageReplyHeader();
        final Records.Reply reply = content.reply;
        final int id = reply == null || reply.id == null ? 0 : date(reply.id);
        if (content.topic != null) {
            result.forum_topic = true;
            if (id == 0) {
                result.reply_to_msg_id = date(content.topic);
            } else {
                result.reply_to_msg_id = id;
                result.reply_to_top_id = date(content.topic);
                result.flags |= 2;
            }
            result.flags |= 16;
        } else if (id != 0) {
            result.reply_to_msg_id = id;
            result.flags |= 16;
        }
        if (reply != null && reply.peer != null) {
            result.reply_to_peer_id = peer(reply.peer);
            result.flags |= 1;
        }
        if (reply != null && reply.quote != null) {
            result.quote = true;
            result.quote_text = reply.quote.text;
            result.flags |= 64;
            result.quote_entities = entities(reply.quote, 0);
            if (!result.quote_entities.isEmpty()) {
                result.flags |= 128;
            }
        }
        return result;
    }

    private static TLRPC.TL_messageReactions reactions(List<Records.Reaction> reactions) {
        final TLRPC.TL_messageReactions result = new TLRPC.TL_messageReactions();
        for (Records.Reaction reaction : reactions) {
            final TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
            count.count = date(reaction.count);
            if (reaction.kind == Records.Reaction.EMOJI) {
                final TLRPC.TL_reactionEmoji emoji = new TLRPC.TL_reactionEmoji();
                emoji.emoticon = reaction.emoji;
                count.reaction = emoji;
            } else if (reaction.kind == Records.Reaction.CUSTOM) {
                final TLRPC.TL_reactionCustomEmoji custom = new TLRPC.TL_reactionCustomEmoji();
                custom.document_id = reaction.custom;
                count.reaction = custom;
            } else {
                count.reaction = new TLRPC.TL_reactionPaid();
            }
            result.results.add(count);
        }
        return result;
    }

    private static void media(TLRPC.TL_message message, Records.Media media, boolean once, Ids ids) {
        final TLRPC.MessageMedia result;
        if (media == null || media.kind == Records.STICKER) {
            result = new TLRPC.TL_messageMediaEmpty();
        } else if (media.kind == Records.PHOTO) {
            result = new TLRPC.TL_messageMediaPhoto();
            result.photo = photo(message.date, media, ids);
        } else {
            result = new TLRPC.TL_messageMediaDocument();
            result.document = document(message.date, media, ids);
            result.round = media.kind == Records.ROUND;
            result.voice = media.kind == Records.VOICE;
            result.video = media.kind == Records.VIDEO;
        }
        if (result.photo != null || result.document != null) {
            result.flags |= 1;
            result.spoiler = media.spoiler;
        }
        message.media = result;
        message.flags |= 512;
        protect(message, false, once);
    }

    /** Marks a message as not to be forwarded, its medium as one that disappears. Takes nothing off; whether anything is new. */
    public static boolean protect(TLRPC.Message message, boolean closed, boolean once) {
        boolean changed = false;
        if (closed && !message.noforwards) {
            message.noforwards = changed = true;
        }
        final TLRPC.MessageMedia media = message.media;
        if (once && (media instanceof TLRPC.TL_messageMediaPhoto && media.photo != null || media instanceof TLRPC.TL_messageMediaDocument && media.document != null)
            && media.ttl_seconds == 0) {
            media.ttl_seconds = ONCE;
            media.flags |= 4;
            changed = true;
        }
        return changed;
    }

    private static TLRPC.Photo photo(int date, Records.Media media, Ids ids) {
        final TLRPC.TL_photo photo = new TLRPC.TL_photo();
        photo.id = ids.random();
        photo.date = date;
        photo.dc_id = NOWHERE;
        photo.file_reference = new byte[0];
        if (media.preview != null) {
            photo.sizes.add(stripped(media.preview));
        }
        final TLRPC.TL_photoSize_layer127 size = new TLRPC.TL_photoSize_layer127();
        size.type = "y";
        size.w = side(media.width);
        size.h = side(media.height);
        size.size = (int) Math.min(Math.max(media.size, 0), Integer.MAX_VALUE);
        size.location = new TLRPC.TL_fileLocationToBeDeprecated();
        size.location.volume_id = NOWHERE;
        size.location.local_id = ids.local();
        photo.sizes.add(size);
        return photo;
    }

    /** A side that is missing or absurd must not become the size of a bitmap. */
    private static int side(Long value) {
        return value == null || value <= 0 || value > 100_000 ? 800 : (int) (long) value;
    }

    private static TLRPC.PhotoSize stripped(byte[] bytes) {
        final TLRPC.TL_photoStrippedSize size = new TLRPC.TL_photoStrippedSize();
        size.type = "i";
        size.bytes = bytes;
        size.w = size.h = 50;
        return size;
    }

    private static TLRPC.Document document(int date, Records.Media media, Ids ids) {
        final TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = ids.random();
        document.date = date;
        document.dc_id = NOWHERE;
        document.file_reference = new byte[0];
        document.size = Math.max(0, media.size);
        document.mime_type = media.mime != null && media.mime.length() <= 127 && media.mime.matches("[A-Za-z0-9.+-]+/[A-Za-z0-9.+_-]+") ? media.mime : mime(media.kind);
        if (media.preview != null) {
            document.thumbs.add(stripped(media.preview));
            document.flags |= 1;
        }
        final double seconds = media.durationMs == null || media.durationMs < 0 ? 0 : media.durationMs / 1000.0;
        if (media.kind == Records.VIDEO || media.kind == Records.ROUND || media.kind == Records.GIF) {
            final TLRPC.TL_documentAttributeVideo video = new TLRPC.TL_documentAttributeVideo();
            video.round_message = media.kind == Records.ROUND;
            video.supports_streaming = media.kind == Records.VIDEO;
            video.duration = seconds;
            video.w = side(media.width);
            video.h = side(media.height);
            document.attributes.add(video);
            if (media.kind == Records.GIF) {
                document.attributes.add(new TLRPC.TL_documentAttributeAnimated());
            }
        } else if (media.kind == Records.VOICE || media.kind == Records.MUSIC) {
            final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
            audio.voice = media.kind == Records.VOICE;
            audio.duration = seconds;
            if (media.title != null) {
                audio.title = media.title;
                audio.flags |= 1;
            }
            if (media.performer != null) {
                audio.performer = media.performer;
                audio.flags |= 2;
            }
            if (media.waveform != null) {
                audio.waveform = media.waveform;
                audio.flags |= 4;
            }
            document.attributes.add(audio);
        } else if (media.width != null && media.height != null) {
            final TLRPC.TL_documentAttributeImageSize size = new TLRPC.TL_documentAttributeImageSize();
            size.w = side(media.width);
            size.h = side(media.height);
            document.attributes.add(size);
        }
        final String name = fileName(media.name);
        if (name != null) {
            final TLRPC.TL_documentAttributeFilename attribute = new TLRPC.TL_documentAttributeFilename();
            attribute.file_name = name;
            document.attributes.add(attribute);
        }
        return document;
    }

    private static String mime(int kind) {
        switch (kind) {
            case Records.VIDEO:
            case Records.ROUND:
            case Records.GIF:
                return "video/mp4";
            case Records.VOICE:
                return "audio/ogg";
            case Records.MUSIC:
                return "audio/mpeg";
            default:
                return "application/octet-stream";
        }
    }

    /** A name another device gives becomes part of a path here: no separators, no control or direction marks. */
    static String fileName(String name) {
        if (name == null) {
            return null;
        }
        final StringBuilder result = new StringBuilder();
        for (int i = 0; i < name.length() && result.length() < 200; i++) {
            final char c = name.charAt(i);
            final int type = Character.getType(c);
            if (type == Character.CONTROL || type == Character.FORMAT || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
                continue;
            }
            result.append("/\\:*?\"<>|".indexOf(c) >= 0 ? '_' : c);
        }
        String clean = result.toString().trim();
        while (clean.startsWith(".")) {
            clean = clean.substring(1);
        }
        return notEmpty(clean);
    }
}
