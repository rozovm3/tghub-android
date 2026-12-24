package org.telegram.tghub.sync;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

import java.lang.reflect.Field;
import java.util.Collections;

public class TranslatorTest {

    private static final long SELF = 1000;

    static final Translator.Ids IDS = new Translator.Ids() {
        private int local = -1000;
        private long random = 1;

        @Override
        public int local() {
            return local--;
        }

        @Override
        public long random() {
            return random++;
        }
    };

    /** Telegram asks its application whether this is a test; here there is no Android to make one. */
    static class Application extends ApplicationLoader {
        @Override
        protected boolean isAndroidTestEnv() {
            return true;
        }
    }

    static {
        try {
            final Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            ApplicationLoader.applicationLoaderInstance = (Application) ((sun.misc.Unsafe) field.get(null)).allocateInstance(Application.class);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** As the history keeps it: written to the database and read again. */
    static TLRPC.Message stored(TLRPC.Message message) {
        final SerializedData out = new SerializedData();
        message.serializeToStream(out);
        final SerializedData in = new SerializedData(out.toByteArray());
        return TLRPC.Message.TLdeserialize(in, in.readInt32(true), true);
    }

    static Records.Copy sent(Records.Copy copy) throws Exception {
        return (Records.Copy) Cbor.decode(Cbor.encode(copy), Records.Body::read);
    }

    static TLRPC.TL_message plain(int id, String text) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = id;
        message.date = 1700000000 + id;
        message.message = text;
        message.peer_id = new TLRPC.TL_peerUser();
        message.peer_id.user_id = 42;
        message.media = new TLRPC.TL_messageMediaEmpty();
        message.flags |= 512;
        return message;
    }

    private static <T extends TLRPC.MessageEntity> T entity(TLRPC.Message message, T entity, int offset, int length) {
        entity.offset = offset;
        entity.length = length;
        message.entities.add(entity);
        message.flags |= 128;
        return entity;
    }

    /** There, back, through this client's own storage, and there again: nothing is lost. */
    private static Records.Copy roundTrip(TLRPC.Message message, int flags) throws Exception {
        final Records.Copy first = sent(Translator.copy(stored(message), 1700009999, flags));
        final TLRPC.Message back = stored(Translator.message(first, SELF, IDS));
        final Records.Copy second = Translator.copy(back, 1700009999, flags);
        assertEquals(CodecTest.hex(Cbor.encode(first)), CodecTest.hex(Cbor.encode(second)));
        return first;
    }

    static TLRPC.TL_message channelPost() {
        final TLRPC.TL_message message = plain(77, "Жирный 👋 код ссылка @user дата");
        message.peer_id = new TLRPC.TL_peerChannel();
        message.peer_id.channel_id = 1234567890;
        message.post = true;
        message.from_id = message.peer_id;
        message.flags |= 256;
        entity(message, new TLRPC.TL_messageEntityBold(), 0, 6);
        entity(message, new TLRPC.TL_messageEntityItalic(), 0, 6);
        entity(message, new TLRPC.TL_messageEntityCustomEmoji(), 7, 2).document_id = -5;
        entity(message, new TLRPC.TL_messageEntityPre(), 10, 3).language = "java";
        entity(message, new TLRPC.TL_messageEntityTextUrl(), 14, 6).url = "https://example.org/?a=b";
        entity(message, new TLRPC.TL_messageEntityMentionName(), 21, 5).user_id = 99;
        entity(message, new TLRPC.TL_messageEntityBlockquote(), 0, 13).collapsed = true;
        final TLRPC.TL_messageEntityFormattedDate date = entity(message, new TLRPC.TL_messageEntityFormattedDate(), 27, 4);
        date.date = 1700000000;
        date.short_time = date.day_of_week = true;
        message.edit_date = 1700000500;
        message.flags |= 32768;
        message.post_author = "Автор";
        message.flags |= 65536;
        message.grouped_id = -77;
        message.flags |= 131072;
        message.via_bot_id = 8;
        message.flags |= 2048;
        message.views = 1000;
        message.flags |= 1024;
        final TLRPC.TL_messageFwdHeader forward = new TLRPC.TL_messageFwdHeader();
        forward.from_id = new TLRPC.TL_peerChannel();
        forward.from_id.channel_id = 5;
        forward.date = 1690000000;
        forward.channel_post = 6;
        forward.flags = 1 | 4;
        message.fwd_from = forward;
        message.flags |= 4;
        final TLRPC.TL_messageReplyHeader reply = new TLRPC.TL_messageReplyHeader();
        reply.forum_topic = true;
        reply.reply_to_msg_id = 70;
        reply.reply_to_top_id = 60;
        reply.quote = true;
        reply.quote_text = "цитата";
        reply.flags = 16 | 2 | 64;
        message.reply_to = reply;
        message.flags |= 8;
        message.reactions = new TLRPC.TL_messageReactions();
        final TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
        count.reaction = new TLRPC.TL_reactionEmoji();
        ((TLRPC.TL_reactionEmoji) count.reaction).emoticon = "👍";
        count.count = 3;
        message.reactions.results.add(count);
        message.flags |= 1 << 20;
        return message;
    }

    @Test
    public void textAndAllAroundIt() throws Exception {
        final Records.Copy copy = roundTrip(channelPost(), Records.DELETED);
        assertEquals(Records.CHANNEL, copy.key.peer.kind);
        assertEquals("the date it was sent, not edited", 1700000077, copy.key.date);
        assertEquals(Records.DELETED | Records.POST, copy.flags);
        assertEquals(8, copy.content.text.entities.size());
        assertEquals(60, (long) copy.content.topic);
        assertEquals(70, (long) copy.content.reply.id);
        assertEquals("34", copy.content.text.entities.get(7).text);
        assertEquals(-1234567890L, Translator.message(copy, SELF, IDS).dialog_id);
    }

    @Test
    public void protectionsAreOnlyAdded() throws Exception {
        final TLRPC.TL_message message = plain(5, "x");
        assertFalse("there is no medium that could disappear", Translator.protect(message, false, true));
        assertTrue(Translator.protect(message, true, false));
        assertFalse("nothing new", Translator.protect(message, true, false));
        assertFalse(Translator.protect(message, false, false));
        assertTrue(message.noforwards);
        assertEquals(Records.NO_FORWARDS, Translator.copy(message, 1, 0).flags);
    }

    @Test
    public void topicsOnlyInForums() throws Exception {
        final TLRPC.TL_message message = plain(5, "x");
        message.reply_to = new TLRPC.TL_messageReplyHeader();
        message.reply_to.reply_to_msg_id = 3;
        message.reply_to.reply_to_top_id = 2;
        message.reply_to.flags = 16 | 2;
        message.flags |= 8;
        assertNull(Translator.copy(message, 1, 0).content.topic);
        assertEquals(3, (long) Translator.copy(message, 1, 0).content.reply.id);
        message.reply_to.forum_topic = true;
        message.reply_to.reply_to_top_id = 0;
        message.reply_to.flags = 16;
        final Records.Copy copy = roundTrip(message, 0);
        assertEquals(3, (long) copy.content.topic);
        assertNull("it only names the topic", copy.content.reply);
    }

    @Test
    public void sendersOfPrivateChats() throws Exception {
        final TLRPC.TL_message incoming = plain(5, "x");
        final Records.Copy copy = Translator.copy(incoming, 1, 0);
        assertEquals(new Records.Peer(Records.USER, 42), copy.content.from);
        incoming.out = true;
        final Records.Copy own = Translator.copy(incoming, 1, 0);
        assertNull("not known here, not made up", own.content.from);
        assertEquals(Records.OUTGOING, own.flags);
        assertEquals(SELF, Translator.message(own, SELF, IDS).from_id.user_id);
    }

    static TLRPC.TL_message withDocument(int id, String mime, TLRPC.DocumentAttribute... attributes) {
        final TLRPC.TL_message message = plain(id, "подпись");
        message.media = new TLRPC.TL_messageMediaDocument();
        message.media.flags = 1;
        final TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = 123;
        document.dc_id = 2;
        document.file_reference = new byte[]{1};
        document.mime_type = mime;
        document.size = 5_000_000_000L;
        Collections.addAll(document.attributes, attributes);
        final TLRPC.TL_photoStrippedSize thumb = new TLRPC.TL_photoStrippedSize();
        thumb.type = "i";
        thumb.bytes = new byte[]{1, 40, 40, 9};
        document.thumbs.add(thumb);
        document.flags = 1;
        message.media.document = document;
        return message;
    }

    static TLRPC.TL_documentAttributeFilename name(String name) {
        final TLRPC.TL_documentAttributeFilename result = new TLRPC.TL_documentAttributeFilename();
        result.file_name = name;
        return result;
    }

    @Test
    public void files() throws Exception {
        final TLRPC.TL_documentAttributeVideo video = new TLRPC.TL_documentAttributeVideo();
        video.w = 640;
        video.h = 360;
        video.duration = 12.345;
        Records.Media media = roundTrip(withDocument(1, "video/mp4", video, name("a.mp4")), 0).content.media;
        assertEquals(Records.VIDEO, media.kind);
        assertEquals(12345, (long) media.durationMs);
        assertEquals(5_000_000_000L, media.size);
        assertArrayEquals(new byte[]{1, 40, 40, 9}, media.preview);
        video.round_message = true;
        assertEquals(Records.ROUND, roundTrip(withDocument(1, "video/mp4", video), 0).content.media.kind);
        video.round_message = false;
        assertEquals(Records.GIF, roundTrip(withDocument(1, "video/mp4", video, new TLRPC.TL_documentAttributeAnimated()), 0).content.media.kind);
        final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
        audio.duration = 7;
        audio.voice = true;
        audio.waveform = new byte[]{5, 6};
        audio.flags = 4;
        media = roundTrip(withDocument(1, "audio/ogg", audio), 0).content.media;
        assertEquals(Records.VOICE, media.kind);
        assertEquals(7000, (long) media.durationMs);
        assertArrayEquals(new byte[]{5, 6}, media.waveform);
        audio.voice = false;
        audio.title = "Песня";
        audio.performer = "Певец";
        audio.flags = 3;
        assertEquals(Records.MUSIC, roundTrip(withDocument(1, "audio/mpeg", audio), 0).content.media.kind);
        assertEquals(Records.FILE, roundTrip(withDocument(1, "application/pdf", name("a.pdf")), 0).content.media.kind);
    }

    @Test
    public void photosAndNothingThatAsksTelegram() throws Exception {
        final TLRPC.TL_message message = plain(3, "");
        message.media = new TLRPC.TL_messageMediaPhoto();
        message.media.flags = 1 | 4;
        message.media.ttl_seconds = 10;
        message.media.spoiler = true;
        final TLRPC.TL_photo photo = new TLRPC.TL_photo();
        photo.id = 9;
        photo.dc_id = 2;
        photo.file_reference = new byte[]{1};
        for (int side : new int[]{90, 1280, 320}) {
            final TLRPC.TL_photoSize size = new TLRPC.TL_photoSize();
            size.type = side == 1280 ? "y" : "m";
            size.w = side;
            size.h = side / 2;
            size.size = side * 10;
            photo.sizes.add(size);
        }
        message.media.photo = photo;
        message.noforwards = true;
        final Records.Copy copy = roundTrip(message, Records.BURNED);
        assertEquals(1280, (long) copy.content.media.width);
        assertEquals(12800, copy.content.media.size);
        assertEquals(Records.BURNED | Records.SELF_DESTRUCT | Records.NO_FORWARDS, copy.flags);
        final TLRPC.Message back = stored(Translator.message(copy, SELF, IDS));
        assertTrue(back.noforwards);
        assertTrue(back.media.ttl_seconds != 0);
        assertEquals(Translator.NOWHERE, back.media.photo.dc_id);
        final TLRPC.PhotoSize size = back.media.photo.sizes.get(back.media.photo.sizes.size() - 1);
        assertEquals(Translator.NOWHERE, size.location.volume_id);
        assertTrue(size.location.local_id < 0);
        final TLRPC.Message file = stored(Translator.message(Translator.copy(withDocument(1, "a/b"), 1, 0), SELF, IDS));
        assertEquals(Translator.NOWHERE, file.media.document.dc_id);
        assertEquals(0, file.media.document.file_reference.length);
        assertEquals(0, file.media.document.access_hash);
    }

    @Test
    public void versions() throws Exception {
        final TLRPC.TL_message message = withDocument(4, "application/pdf", name("a.pdf"));
        assertEquals(message.date, Translator.version(message, 1700005000).date);
        message.edit_date = 1700001000;
        message.flags |= 32768;
        final Records.Version version = Translator.version(stored(message), 1700005000);
        assertEquals(1700001000, version.date);
        final TLRPC.Message back = stored(Translator.message(version, false, IDS));
        assertEquals(version, Translator.version(back, 1700005000));
        assertEquals(version.key(), Translator.versionKey(back));
        assertEquals("the key is of the message as sent", message.date, version.key().message.date);
    }

    @Test
    public void inWords() throws Exception {
        final TLRPC.TL_message message = plain(9, "");
        final TLRPC.TL_messageMediaContact contact = new TLRPC.TL_messageMediaContact();
        contact.first_name = "Имя";
        contact.last_name = "";
        contact.phone_number = "123";
        contact.vcard = "";
        message.media = contact;
        final Records.Copy copy = sent(Translator.copy(stored(message), 1, 0));
        assertEquals("👤 Имя\n123", copy.content.described);
        assertNull(copy.content.media);
        assertEquals("👤 Имя\n123", Translator.message(copy, SELF, IDS).message);
        copy.content.text = new Records.Text("текст", Collections.singletonList(new Records.Entity(0, 5, Records.BOLD, null, null)));
        final TLRPC.Message both = Translator.message(copy, SELF, IDS);
        assertEquals("👤 Имя\n123\nтекст", both.message);
        assertEquals("текст", both.message.substring(both.entities.get(0).offset));
    }

    @Test
    public void namesOfFiles() {
        assertEquals("_.._etc_passwd", Translator.fileName("/../etc/passwd"));
        assertEquals("agpj.exe", Translator.fileName("a\u202Egpj.exe\n"));
        assertEquals("nomedia", Translator.fileName("..nomedia"));
        assertNull(Translator.fileName("..."));
        assertNull(Translator.fileName(null));
        assertEquals("C__a", Translator.fileName("C:\\a"));
    }

    @Test
    public void linksOfOursDoNotCome() {
        final Records.Text text = new Records.Text("abc", java.util.Arrays.asList(new Records.Entity(0, 3, Records.TEXT_URL, null, Translator.LOAD + "1"),
            new Records.Entity(0, 2, Records.TEXT_URL, null, "TGHUB-SYNC://join?h=x"), new Records.Entity(0, 1, Records.TEXT_URL, null, "https://example.org")));
        assertEquals(1, Translator.entities(text, 0).size());
    }

    @Test
    public void whatNeverTravels() {
        for (long dialog : new long[]{0, 777000, 489000, 93372553, SELF, 0x4000000000000000L | 5, Long.MIN_VALUE | 5}) {
            assertFalse(Long.toString(dialog), Translator.travels(dialog, SELF));
        }
        assertTrue(Translator.travels(42, SELF));
        assertTrue(Translator.travels(-1234567890123L, SELF));
        final TLRPC.TL_message local = plain(5, "x");
        local.id = -5;
        assertNull(Translator.copy(local, 1, 0));
        assertNotNull(Translator.copy(plain(5, null), 1, 0));
    }
}
