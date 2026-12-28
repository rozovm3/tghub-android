package org.telegram.tghub;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tghub.sync.Output;
import org.telegram.tghub.sync.Progress;

import java.util.Locale;

/**
 * TGHub's own strings, Russian or English: Telegram's server language packs have no TGHub keys, and
 * strings.xml entries would be overridden by them.
 */
public final class TGHubStrings {

    private TGHubStrings() {
    }

    private static boolean isRussian() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        return locale != null && "ru".equalsIgnoreCase(locale.getLanguage());
    }

    private static String pick(String ru, String en) {
        return isRussian() ? ru : en;
    }

    public static String tghub() {
        return "TGHub";
    }

    /**
     * The intro's first page, as on iOS: the app is an unofficial client working on Telegram's API (API terms 2.2).
     * Two lines, as Telegram's own text there, so it stays above the page dots.
     */
    public static String introFirstPage() {
        return pick("**Неофициальный** клиент Telegram.\nРаботает на **Telegram API**.",
                "An **unofficial** Telegram client.\nIt works on the **Telegram API**.");
    }

    public static String tghubInfo() {
        return pick("Режим призрака, внешний вид, поведение", "Ghost Mode, appearance, behavior");
    }

    public static String ghostMode() {
        return pick("Режим призрака", "Ghost Mode");
    }

    public static String dontReadMessages() {
        return pick("Не читать сообщения", "Don't read messages");
    }

    public static String dontReadStories() {
        return pick("Не читать истории", "Don't read stories");
    }

    public static String dontSendOnline() {
        return pick("Не отправлять «онлайн»", "Don't send online status");
    }

    public static String dontSendTyping() {
        return pick("Не отправлять «печатает»", "Don't send typing status");
    }

    public static String ghostModeFooter() {
        return pick(
            "Настройки этого аккаунта. Чтобы прочитать сообщения вручную, нажмите на сообщение и выберите «Прочитать»: будут прочитаны оно и всё, что выше.",
            "Settings of this account. To mark messages as read, press a message and choose Read: it and everything above it is marked read."
        );
    }

    public static String readMessage() {
        return pick("Прочитать", "Read");
    }

    public static String appIcon() {
        return pick("Иконка приложения", "App icon");
    }

    public static String sendOfflineAfterOnline() {
        return pick("Автоматический «офлайн»", "Go offline automatically");
    }

    public static String lockHint() {
        return pick("Зажмите любую опцию, чтобы зафиксировать её значение: переключатель «Режим призрака» её не меняет. «Автоматический «офлайн»» отправляет «не в сети» сразу после ваших сообщений и реакций и работает вместе с «Не отправлять «онлайн»».", "Press and hold an option to lock its value: the Ghost Mode switch leaves it alone. \"Go offline automatically\" sends \"offline\" right after your messages and reactions and works together with \"Don't send online status\".");
    }

    public static String readAfterAction() {
        return pick("Читать при действиях", "Read on interaction");
    }

    public static String readAfterActionFooter() {
        return pick("Чат читается, когда вы отправляете в него сообщение или реакцию. Действует, пока включено «Не читать сообщения».", "A chat is marked read when you send a message or a reaction to it. Works while \"Don't read messages\" is on.");
    }

    public static String useScheduledMessages() {
        return pick("Использовать отложку", "Use scheduled messages");
    }

    public static String useScheduledMessagesFooter() {
        return pick("Пока режим призрака включён, сообщения уходят отложенными на 12 секунд, с файлами дольше: сама отправка не показывает вас «в сети». Не действует в Избранном и секретных чатах.", "While Ghost Mode is on, messages go out scheduled 12 seconds ahead, longer with files, so sending them does not show you online. Not in Saved Messages or secret chats.");
    }

    public static String sendWithoutSound() {
        return pick("Отправлять без звука", "Send without sound");
    }

    public static String sendWithoutSoundNever() {
        return pick("Никогда", "Never");
    }

    public static String sendWithoutSoundInGhostMode() {
        return pick("В режиме призрака", "In Ghost Mode");
    }

    public static String sendWithoutSoundAlways() {
        return pick("Всегда", "Always");
    }

    public static String suggestGhostModeForStories() {
        return pick("Предлагать призрака для историй", "Suggest Ghost Mode for stories");
    }

    public static String suggestGhostModeForStoriesFooter() {
        return pick("Когда вы открываете истории, а «Не читать истории» выключено, спросить, отправлять ли просмотры.", "When you open stories while \"Don't read stories\" is off, ask whether to send the views.");
    }

    public static String showGhostInTitle() {
        return pick("Показывать призрака в заголовке", "Show the ghost in the title");
    }

    public static String showGhostInTitleFooter() {
        return pick("Значок рядом с TGHub в списке чатов, пока режим призрака включён.", "The icon next to TGHub in the chat list while Ghost Mode is on.");
    }

    public static String storyPromptText() {
        return pick("Не отправлять просмотры историй? Авторы не увидят вас среди зрителей. Это включит «Не читать истории».", "Don't send story views? Authors won't see you among the viewers. This turns \"Don't read stories\" on.");
    }

    public static String storyPromptHide() {
        return pick("Не отправлять", "Don't send");
    }

    public static String storyPromptView() {
        return pick("Смотреть открыто", "View normally");
    }

    public static String turnGhostModeOn() {
        return pick("Включить режим призрака", "Turn Ghost Mode on");
    }

    public static String turnGhostModeOff() {
        return pick("Выключить режим призрака", "Turn Ghost Mode off");
    }

    // --- message history (docs/spec/message-history.md) ---

    public static String messageHistory() {
        return pick("Сохранение сообщений", "Message saving");
    }

    public static String saveDeleted() {
        return pick("Сохранять удалённые сообщения", "Save deleted messages");
    }

    public static String saveEdits() {
        return pick("Сохранять историю изменений", "Save edit history");
    }

    public static String saveMedia() {
        return pick("Сохранять медиа", "Save media");
    }

    /** At the row of "Save media" on the screen before. */
    public static String mediaOff() {
        return pick("Выкл.", "Off");
    }

    public static String mediaSave() {
        return pick("Сохранять", "Save");
    }

    public static String mediaSaveFooter() {
        return pick("Выключенное не копируется: от удалённого сообщения останутся текст и заглушка.",
                "What is off is not copied: a deleted message keeps its text and a placeholder.");
    }

    public static String mediaAhead() {
        return pick("Скачивать сразу", "Download at once");
    }

    public static String mediaAheadFooter() {
        return pick("Новые медиа скачиваются, не дожидаясь открытия чата. Иначе удалённое может остаться без файла. Расходует трафик и место в кэше Telegram.",
                "New media is downloaded before you open the chat. Otherwise a deleted message may be left without its file. Uses traffic and space in Telegram's cache.");
    }

    public static String mediaAheadLimit() {
        return pick("Не больше", "Max size");
    }

    public static String mediaAheadLimitFooter() {
        return pick("На фото, голосовые и кружки не действует.", "Does not apply to photos, voice and video messages.");
    }

    public static String mediaLimit(int megabytes) {
        return megabytes + pick(" МБ", " MB");
    }

    public static String mediaAheadWifiOnly() {
        return pick("Скачивать сразу только по Wi-Fi", "Download at once on Wi-Fi only");
    }

    public static String mediaAheadRoaming() {
        return pick("Скачивать сразу в роуминге", "Download at once when roaming");
    }

    public static String mediaAheadOff() {
        return pick("Сейчас ничего не скачивается сразу: в Telegram выключена автозагрузка для этой сети.",
                "Nothing is downloaded at once now: auto-download is off in Telegram for this network.");
    }

    /** {@code kinds}: listed with commas, empty for none. */
    public static String mediaAheadSummary(String kinds) {
        return kinds.isEmpty() ? pick("Сразу ничего", "Nothing at once") : pick("Сразу: ", "At once: ") + kinds;
    }

    public static String mediaNotSaved() {
        return pick("Не сохраняются", "Not saved");
    }

    public static String saveFormatting() {
        return pick("Сохранять форматирование", "Save formatting");
    }

    public static String saveReactions() {
        return pick("Сохранять реакции", "Save reactions");
    }

    public static String saveInBots() {
        return pick("Сохранять в чатах с ботами", "Save in chats with bots");
    }

    public static String chatsPrivate() {
        return pick("Личные чаты", "Private chats");
    }

    public static String chatsGroups() {
        return pick("Группы", "Groups");
    }

    public static String chatsChannels() {
        return pick("Каналы", "Channels");
    }

    public static String chatsPrivateGroups() {
        return pick("Приватные группы", "Private groups");
    }

    public static String chatsPublicGroups() {
        return pick("Публичные группы", "Public groups");
    }

    public static String chatsPrivateChannels() {
        return pick("Приватные каналы", "Private channels");
    }

    public static String chatsPublicChannels() {
        return pick("Публичные каналы", "Public channels");
    }

    public static String messageHistoryFooter() {
        return pick("Удалённое сообщение остаётся в чате с меткой, прежние версии изменённых можно посмотреть в меню сообщения. Медиа сохраняется, если файл успел скачаться; что скачивать сразу, выбирается в «Сохранять медиа». Всё хранится на этом устройстве, а с TGHub Sync — ещё и на вашем сервере в зашифрованном виде и на других ваших устройствах.",
                "A deleted message stays in the chat with a mark; earlier versions of edited ones are in the message menu. Media is saved if its file has been downloaded in time; choose what to download at once under \u201cSave media\u201d. Everything is stored on this device and, with TGHub Sync, also encrypted on your server and on your other devices.");
    }

    public static String saveWhatFooter() {
        return pick("Свои удаления не сохраняются; чтобы оставить своё сообщение у себя, отметьте «Оставить у себя» при удалении.",
                "Your own deletions are not saved; to keep your message for yourself, tick \u201cKeep for me\u201d when deleting.");
    }

    public static String marksHeader() {
        return pick("Вид", "Appearance");
    }

    public static String deletedMark() {
        return pick("Метка удалённых", "Deleted mark");
    }

    public static String editedMark() {
        return pick("Метка изменённых", "Edited mark");
    }

    public static String iconsInsteadOfMarks() {
        return pick("Иконки вместо меток", "Icons instead of marks");
    }

    public static String viewAnyTimes(boolean video) {
        return video
            ? pick("Это видео можно смотреть сколько угодно.", "You can watch this video as many times as you like.")
            : pick("Это фото можно смотреть сколько угодно.", "You can view this photo as many times as you like.");
    }

    public static String marksFooter(String edited, String deleted, String burned) {
        return pick("Иконки: изменено — " + edited + ", удалено — " + deleted + ", сгорело — " + burned + ". Метки удалённых и изменённых действуют, когда иконки выключены; «сгорело» всегда " + burned + ".",
            "Icons: edited " + edited + ", deleted " + deleted + ", burned " + burned + ". The deleted and edited marks apply with icons off; burned is always " + burned + ".");
    }

    public static String translucentDeleted() {
        return pick("Полупрозрачные удалённые", "Translucent deleted messages");
    }

    public static String markNone() {
        return pick("Нет", "None");
    }

    public static String markCustom() {
        return pick("Свой текст", "Custom text");
    }

    public static String markDefaultEdited() {
        return pick("Как в Telegram", "As in Telegram");
    }

    public static String keepSaved() {
        return pick("Хранить сохранённое", "Keep saved data");
    }

    public static String keepSavedFooter() {
        return pick("Срок считается от момента удаления или изменения. Старше срока — удаляется само при запуске и раз в сутки.",
                "Counted from the moment of deletion or edit. Older data is removed by itself at start and once a day.");
    }

    public static String retention(int days) {
        switch (days) {
            case 0:
                return pick("Всегда", "Forever");
            case 365:
                return pick("1 год", "1 year");
            case 90:
                return pick("3 месяца", "3 months");
            case 30:
                return pick("1 месяц", "1 month");
            case 7:
                return pick("1 неделя", "1 week");
            default:
                return days + pick(" дн.", " days");
        }
    }

    public static String storageUsage() {
        return pick("Использование памяти", "Storage usage");
    }

    public static String storageUsageInfo() {
        return pick("Только сохранённое TGHub: удалённые сообщения, версии изменений и копии их медиа. Кэш Telegram и сообщения на сервере не трогаются.",
                "Only what TGHub saved: deleted messages, edit versions and copies of their media. Telegram's cache and the messages on the server are not touched.");
    }

    public static String storageTotal() {
        return pick("Всего сохранено", "Saved in total");
    }

    public static String kind(int kind) {
        switch (kind) {
            case TGHubHistoryStore.KIND_PHOTO:
                return pick("Фото", "Photos");
            case TGHubHistoryStore.KIND_VIDEO:
                return pick("Видео", "Videos");
            case TGHubHistoryStore.KIND_FILE:
                return pick("Файлы", "Files");
            case TGHubHistoryStore.KIND_VOICE:
                return pick("Голосовые и кружки", "Voice and video messages");
            case TGHubHistoryStore.KIND_MUSIC:
                return pick("Музыка", "Music");
            case TGHubHistoryStore.KIND_GIF:
                return "GIF";
            case TGHubHistoryStore.KIND_TEXT:
            default:
                return pick("Текст и версии изменений", "Text and edit versions");
        }
    }

    public static String saveReadDates() {
        return pick("Сохранять дату чтения", "Save read time");
    }

    public static String saveLastSeen() {
        return pick("Сохранять последний онлайн", "Save last seen");
    }

    public static String seenNotBefore(String time) {
        return pick("был(а) не раньше " + time, "last seen no earlier than " + time);
    }

    /** Where there is little room, in a chat's header: the sign says that it is not exact. */
    public static final String ABOUT = "\u2248";

    public static String seenAbout(String when) {
        return pick("был(а) " + ABOUT + " " + when, "last seen " + ABOUT + " " + when);
    }

    public static String yesterday() {
        return pick("вчера", "yesterday");
    }

    public static String yesterdayAt(String time) {
        return pick("вчера в " + time, "yesterday at " + time);
    }

    public static String youHideYours() {
        return pick("Вы скрыли своё время, поэтому не видите чужое", "You hide your time, so you do not see that of others");
    }

    public static String telegramSays(String status) {
        return "Telegram: " + status;
    }

    /** By what it is known ({@link TGHubLastSeen}). */
    public static String seenBy(int reason) {
        switch (reason) {
            case TGHubLastSeen.MESSAGE:
                return pick("написал(а) сообщение", "wrote a message");
            case TGHubLastSeen.EDIT:
                return pick("изменил(а) сообщение", "edited a message");
            case TGHubLastSeen.REACTION:
                return pick("поставил(а) реакцию", "reacted to a message");
            case TGHubLastSeen.TYPING:
                return pick("печатал(а)", "was typing");
            case TGHubLastSeen.RECORDING:
                return pick("записывал(а) сообщение", "was recording a message");
            case TGHubLastSeen.READ:
                return pick("прочитал(а) ваше сообщение", "read your message");
            case TGHubLastSeen.ONLINE:
                return pick("был(а) в сети до того, как время скрыли", "was online before the time was hidden");
            case TGHubLastSeen.STORY:
                return pick("опубликовал(а) историю", "posted a story");
            case TGHubLastSeen.CALLED:
                return pick("звонил(а) вам", "called you");
            case TGHubLastSeen.ANSWERED:
                return pick("ответил(а) на ваш звонок", "answered your call");
            case TGHubLastSeen.DECLINED:
                return pick("сбросил(а) ваш звонок", "declined your call");
            case TGHubLastSeen.VIDEO_CHAT:
                return pick("вошёл(ла) в видеочат группы", "joined a video chat of a group");
            case TGHubLastSeen.JOINED:
                return pick("вступил(а) в группу", "joined a group");
            case TGHubLastSeen.LEFT:
                return pick("вышел(ла) из группы", "left a group");
            case TGHubLastSeen.PINNED:
                return pick("закрепил(а) сообщение", "pinned a message");
            case TGHubLastSeen.THEME:
                return pick("сменил(а) тему чата", "changed the chat theme");
            case TGHubLastSeen.TIMER:
                return pick("сменил(а) таймер чата", "changed the chat timer");
            case TGHubLastSeen.SCREENSHOT:
                return pick("сделал(а) снимок экрана", "took a screenshot");
            case TGHubLastSeen.PHOTO:
                return pick("сменил(а) фото профиля", "changed the profile photo");
            case TGHubLastSeen.NAME:
                return pick("сменил(а) имя", "changed the name");
            case TGHubLastSeen.EMOJI_STATUS:
                return pick("сменил(а) эмодзи-статус", "changed the emoji status");
            case TGHubLastSeen.STORY_VIEW:
                return pick("посмотрел(а) вашу историю", "viewed your story");
            case TGHubLastSeen.VOTE:
                return pick("проголосовал(а) в опросе", "voted in a poll");
            case TGHubLastSeen.GROUP_READ:
                return pick("прочитал(а) сообщение в группе", "read a message in a group");
            case TGHubLastSeen.GIFT:
                return pick("подарил(а) подарок", "sent a gift");
            case TGHubLastSeen.PAYMENT:
                return pick("прислал(а) платёж", "sent a payment");
            case TGHubLastSeen.GAME:
                return pick("сыграл(а) в игру", "played a game");
            default:
                return pick("пользовался(лась) Telegram", "used Telegram");
        }
    }

    public static String timesFooter() {
        return pick("Когда собеседник прочитал ваше сообщение и когда он точно пользовался Telegram — для случаев, когда Telegram этого не показывает. TGHub запоминает только то, что Telegram и так прислал этому устройству, и ничего дополнительно не запрашивает. Одна последняя запись на человека, только на этом устройстве. Настройка общая, записи у каждого аккаунта свои. Выключение прячет записи, «Очистить» удаляет их во всех аккаунтах.",
                "When the other person read your message and when they certainly used Telegram, for the cases when Telegram does not show it. TGHub remembers only what Telegram has sent to this device anyway and asks for nothing more. One last record per person, on this device only. The setting is shared, each account has its own records. Switching off hides the records, \u201cClear\u201d deletes them in all accounts.");
    }

    public static String clearTimes() {
        return pick("Очистить", "Clear");
    }

    public static String clearTimesConfirm() {
        return pick("Удалить сохранённые времена всех людей во всех аккаунтах?", "Delete the saved times of all people in all accounts?");
    }

    /** {@code day} null: today. */
    public static String readAt(String day, String time) {
        return day == null ? pick("Прочитано в " + time, "Read at " + time) : pick("Прочитано " + day + " в " + time, "Read on " + day + " at " + time);
    }

    /** {@code day} null: today, or the times have their days. */
    public static String readBetween(String day, String from, String to) {
        return day == null ? pick("Прочитано между " + from + " и " + to, "Read between " + from + " and " + to)
            : pick("Прочитано " + day + " между " + from + " и " + to, "Read on " + day + " between " + from + " and " + to);
    }

    public static String clearSelected() {
        return pick("Очистить выбранное", "Clear selected");
    }

    public static String clearSelectedConfirm() {
        return pick("Удалить выбранное из сохранённого TGHub? Медиа заменится заглушкой, «Текст и версии изменений» убирает сохранённые сообщения целиком.",
                "Remove the selected data from what TGHub saved? Media is replaced by a placeholder; \u201cText and edit versions\u201d removes the saved messages entirely.");
    }

    public static String chatsBySize() {
        return pick("Чаты", "Chats");
    }

    /** Of a kind of saved media without any file here. */
    public static String notOnThisDevice() {
        return pick("нет на этом устройстве", "not on this device");
    }

    public static String nothingSaved() {
        return pick("Ничего не сохранено", "Nothing saved");
    }

    public static String mediaClearedStub() {
        return pick("📎 медиа удалено из сохранённого", "📎 media removed from saved data");
    }

    public static String keepForMe() {
        return pick("Оставить у себя", "Keep for me");
    }

    public static String editHistory() {
        return pick("История изменений", "Edit history");
    }

    public static String deleteForMe() {
        return pick("Удалить у себя", "Delete for me");
    }

    public static String deletedMessages() {
        return pick("Удалённые сообщения", "Deleted messages");
    }

    public static String clearDeletedInChat() {
        return pick("Очистить удалённые в этом чате", "Clear deleted in this chat");
    }

    public static String clearDeletedInChatConfirm() {
        return pick("Убрать все сохранённые удалённые сообщения этого чата? На серверы Telegram ничего не уходит.",
                "Remove all saved deleted messages of this chat? Nothing is sent to Telegram's servers.");
    }

    public static String deleteForMeConfirm() {
        return pick("Убрать это сообщение из сохранённых? На серверы Telegram ничего не уходит.",
                "Remove this message from saved data? Nothing is sent to Telegram's servers.");
    }

    public static String deletedMessagesEmpty() {
        return pick("В этом чате нет сохранённых удалённых сообщений", "No saved deleted messages in this chat");
    }


    public static String deletedMessagesHint() {
        return pick("Нажмите, чтобы перейти к сообщению; удерживайте, чтобы удалить у себя.", "Tap to go to the message; hold to delete it for yourself.");
    }

    public static String versionReplaced(String date) {
        return pick("Изменено ", "Edited ") + date;
    }

    public static String deleteVersionConfirm() {
        return pick("Удалить эту версию из сохранённых?", "Delete this version from the saved ones?");
    }

    public static String currentVersion() {
        return pick("Текущая версия", "Current version");
    }

    public static String markAsViewed() {
        return pick("Отметить просмотренным", "Mark as viewed");
    }

    public static String deletedLabel() {
        return pick("удалено", "deleted");
    }

    public static String burnedLabel() {
        return pick("сгорело", "burned");
    }

    public static String search() {
        return pick("Поиск", "Search");
    }

    public static String copy() {
        return pick("Копировать", "Copy");
    }

    public static String delete() {
        return pick("Удалить", "Delete");
    }

    // --- per-chat exceptions (docs/spec/chat-exceptions.md) ---

    public static String exceptionTitle(int kind) {
        switch (kind) {
            case TGHubChatExceptions.KIND_READ:
                return pick("Чтение", "Reading");
            case TGHubChatExceptions.KIND_TYPING:
                return pick("Печатает", "Typing");
            case TGHubChatExceptions.KIND_SAVE:
            default:
                return pick("Сохранение", "Saving");
        }
    }

    public static String exceptionValue(int kind, int value) {
        if (value == TGHubChatExceptions.DEFAULT) {
            return pick("По умолчанию", "Default");
        }
        final boolean never = value == TGHubChatExceptions.NEVER;
        switch (kind) {
            case TGHubChatExceptions.KIND_READ:
                return never ? pick("Никогда не читать", "Never read") : pick("Всегда читать", "Always read");
            case TGHubChatExceptions.KIND_TYPING:
                return never ? pick("Никогда не отправлять", "Never send") : pick("Всегда отправлять", "Always send");
            case TGHubChatExceptions.KIND_SAVE:
            default:
                return never ? pick("Не сохранять", "Don't save") : pick("Всегда сохранять", "Always save");
        }
    }

    // --- the list of chat exceptions (docs/spec/chat-exceptions.md, "Список исключений") ---

    public static String chatExceptions() {
        return pick("Исключения чатов", "Chat Exceptions");
    }

    public static String exceptionsAll() {
        return pick("Все", "All");
    }

    public static String exceptionsNone() {
        return pick("Исключений нет. Они задаются в самом чате: меню → «TGHub».",
                "No exceptions. They are set in the chat itself: menu → “TGHub”.");
    }

    public static String unknownChat() {
        return pick("Неизвестный чат", "Unknown Chat");
    }

    public static String openChat() {
        return pick("Открыть чат", "Open Chat");
    }

    public static String exceptionReset() {
        return pick("Вернуть «По умолчанию»", "Reset to Default");
    }

    public static String exceptionsResetAll() {
        return pick("Сбросить все", "Reset All");
    }

    public static String exceptionsResetQuestion(int count) {
        return pick("Сбросить исключения чатов: " + count + "?", "Reset the exceptions of " + (count == 1 ? "1 chat?" : count + " chats?"));
    }

    public static String exceptionsResetInfo() {
        return pick("Для этих чатов снова будут действовать общие настройки «Сохранения сообщений» и «Режима призрака».",
                "The general settings of Message Saving and Ghost Mode will apply to these chats again.");
    }

    public static String exceptionsResetWeaker(int count) {
        return pick("После сброса чаты, которые вы открываете, снова будут отмечаться прочитанными, а «печатает» — отправляться: " + count + ".",
                "After the reset, chats you open will be marked as read again, or “typing” will be sent: " + count + ".");
    }

    public static String exceptionsResetReadsOnAction(int count) {
        return pick("После сброса ваше сообщение или реакция снова отметит чат прочитанным («Читать при действиях»): " + count + ".",
                "After the reset, your message or reaction will mark the chat as read again (“Read on interaction”): " + count + ".");
    }

    public static String exceptionsStayElsewhere() {
        return pick("На других ваших устройствах исключения «Чтение» и «Печатает» останутся.",
                "On your other devices the Reading and Typing exceptions stay.");
    }

    public static String clearDeletedShort() {
        return pick("Очистить удалённые", "Clear deleted");
    }

    // --- interface settings (docs/spec/interface.md, "Тексты") ---

    public static String perAccountFooter() {
        return pick("Свои у каждого аккаунта.", "Separate for each account.");
    }

    public static String wholeAppFooter() {
        return pick("Общие для всех аккаунтов.", "Shared by all accounts.");
    }

    public static String appearance() {
        return pick("Внешний вид", "Appearance");
    }

    public static String behavior() {
        return pick("Поведение", "Behavior");
    }

    public static String sectionMessages() {
        return pick("Сообщения", "Messages");
    }

    public static String sectionTimeAndNumbers() {
        return pick("Время и числа", "Time and numbers");
    }

    public static String sectionProfile() {
        return pick("Профиль", "Profile");
    }

    public static String sectionMessageMenu() {
        return pick("Меню сообщения", "Message menu");
    }

    public static String archive() {
        return pick("Архив", "Archive");
    }

    public static String sectionNotifications() {
        return pick("Уведомления и вибрация", "Notifications and vibration");
    }

    public static String sectionTimes() {
        return pick("Онлайн и прочтение", "Last Seen and Read Time");
    }

    public static String sectionTranslation() {
        return pick("Перевод", "Translation");
    }

    public static String noTails() {
        return pick("Убрать хвост у сообщений", "Remove message tails");
    }

    public static String hideShareButton() {
        return pick("Скрыть боковую кнопку «Поделиться»", "Hide side Share button");
    }

    public static String forwardCount() {
        return pick("Показывать число пересылок", "Show forward count");
    }

    public static String onlineDot() {
        return pick("Показывать индикатор онлайна", "Show online indicator");
    }

    public static String messagesFooter() {
        return pick("Индикатор онлайна — точка на аватарах в группах. Метки «изменено» и «удалено» настраиваются в «Сохранении сообщений».",
                "The online indicator is a dot on avatars in groups. The \u201cedited\u201d and \u201cdeleted\u201d marks are set in \u201cMessage saving\u201d.");
    }

    public static String earlyPollResults() {
        return pick("Итоги до голосования", "Results before voting");
    }

    public static String earlyPollResultsInfo() {
        return pick("Голоса у каждого варианта опроса, пока вы не проголосовали", "Votes for each poll option before you vote");
    }

    public static String zalgoFilter() {
        return pick("Фильтр «zalgo»", "\u201cZalgo\u201d filter");
    }

    public static String zalgoFilterInfo() {
        return pick("Убирает значки, которые наползают на соседние строки", "Removes marks that spill over other lines");
    }

    public static String seconds() {
        return pick("Время с секундами", "Time with seconds");
    }

    public static String secondsInfo() {
        return "12:34 → 12:34:56";
    }

    public static String exactNumbers() {
        return pick("Числа без округления", "Exact numbers");
    }

    public static String exactNumbersInfo() {
        return pick("1,2K → 1 234", "1.2K → 1,234");
    }

    public static String relativeLastSeen() {
        return pick("Относительное время онлайна", "Relative last seen");
    }

    public static String relativeLastSeenInfo(boolean on) {
        return on
            ? pick("был(а) 5 минут назад", "last seen 5 minutes ago")
            : pick("был(а) в 12:34:56", "last seen at 12:34:56");
    }

    public static String showIdAndDc() {
        return pick("Показывать ID и DC", "Show ID and DC");
    }

    public static String idMode(int mode) {
        switch (mode) {
            case TGHubInterface.ID_HIDDEN:
                return pick("Не показывать", "Don't show");
            case TGHubInterface.ID_BOT_API:
                return "Bot API";
            case TGHubInterface.ID_TELEGRAM_API:
            default:
                return "Telegram API";
        }
    }

    public static String hidePhone() {
        return pick("Скрыть номер телефона", "Hide phone number");
    }

    public static String phoneHidden() {
        return pick("Номер скрыт", "Number hidden");
    }

    public static String profileFooter() {
        return pick("Bot API добавляет минус для групп и −100 для супергрупп и каналов. Номер скрывается только на этом устройстве. Кто его видит, задаётся в разделе «Конфиденциальность».",
                "Bot API adds a minus sign for groups and −100 for supergroups and channels. The number is hidden on this device only. Who can see it is set in Privacy.");
    }

    public static String menuItems() {
        return pick("Пункты меню", "Menu items");
    }

    public static String menuItem(TGHubInterface.Option option) {
        switch (option) {
            case MENU_COPY_PHOTO:
                return pick("Копировать фото", "Copy Photo");
            case MENU_SAVE:
                return pick("Сохранить в Избранное", "Save to Saved Messages");
            case MENU_REPEAT:
                return pick("Повторить", "Repeat");
            case MENU_CLEAR:
                return pick("Очистить", "Clear");
            case MENU_EDIT_HISTORY:
                return editHistory();
            case MENU_REPORT:
                return pick("Пожаловаться", "Report");
            case MENU_DETAILS:
            default:
                return pick("Подробности", "Details");
        }
    }

    public static String groupMenu() {
        return pick("Группировать меню сообщения", "Group message menu");
    }

    public static String messageMenuFooter() {
        return pick("Группировка собирает основные действия в ряд значков внизу меню.", "Grouping puts the main actions in a row of icons at the bottom of the menu.");
    }

    public static String hideArchive() {
        return pick("Скрыть архив из списка чатов", "Hide archive from chat list");
    }

    public static String archiveOnPull() {
        return pick("Открывать архив при вытягивании", "Open archive on pull");
    }

    public static String noUnarchiveSwipe() {
        return pick("Отключить жест «Вернуть»", "Disable \u201cUnarchive\u201d swipe");
    }

    public static String archiveFooter() {
        return pick("Скрытый архив открывается из меню ⋮ списка чатов. Свайп влево не будет возвращать чаты из архива.",
                "A hidden archive opens from the ⋮ menu of the chat list. Swiping left will not unarchive chats.");
    }

    public static String instantNotifications() {
        return pick("Уведомления без задержки", "Notifications without delay");
    }

    public static String instantNotificationsInfo() {
        return pick("Могут прийти, даже если вы читаете чат на другом устройстве", "May arrive even if you are reading the chat on another device");
    }

    public static String vibration() {
        return pick("Вибрация в приложении", "In-app vibration");
    }

    public static String background() {
        return pick("Работать в фоне", "Work in the background");
    }

    public static String backgroundInfo() {
        return pick("Удалённые сообщения сохраняются и Sync работает, даже когда TGHub закрыт. Вверху будет постоянное уведомление, батарея тратится немного больше.",
            "Deleted messages are saved and Sync works even when TGHub is closed. There will be a permanent notification at the top, and the battery is used a little more.");
    }

    public static String backgroundRunning() {
        return pick("Работает в фоне", "Working in the background");
    }

    public static String backgroundTurnOff() {
        return pick("Выключить", "Turn off");
    }

    public static String backgroundBattery() {
        return pick("Снять ограничение батареи", "Lift the battery restriction");
    }

    public static String backgroundAutostart() {
        return pick("Разрешить автозапуск", "Allow autostart");
    }

    public static String backgroundRestricted() {
        return pick("Телефон может закрывать TGHub, чтобы беречь батарею. Разрешите ему работать без ограничений.",
            "The phone may close TGHub to save the battery. Allow it to work without restrictions.");
    }

    public static String backgroundAutostartInfo() {
        return pick("Без автозапуска телефон может не вернуть TGHub после перезагрузки или закрытия. Если нужная страница не открылась, найдите «Автозапуск» в настройках телефона.",
            "Without autostart the phone may not bring TGHub back after a reboot or after it was closed. If the right page did not open, look for \"Autostart\" in the phone's settings.");
    }

    public static String backgroundLockInfo() {
        return pick("Телефон может закрыть TGHub, даже если всё разрешено. Может помочь замок на карточке TGHub в списке недавних приложений: он в её меню, а на некоторых телефонах ставится долгим нажатием или движением вниз.",
            "The phone may close TGHub even if everything is allowed. A lock on TGHub's card in the list of recent apps may help: it is in the card's menu; on some phones, press and hold the card or pull it down.");
    }

    public static String backgroundKeepsOn() {
        return pick("Включено, пока TGHub работает в фоне: «Настройки ▸ TGHub ▸ Поведение»", "On while TGHub works in the background: Settings ▸ TGHub ▸ Behavior");
    }

    public static String translateTo() {
        return pick("Целевой язык", "Translate to");
    }

    public static String appLanguage() {
        return pick("Язык приложения", "App language");
    }

    public static String translationSettings() {
        return pick("Настройки перевода", "Translation settings");
    }

    public static String photoCopied() {
        return pick("Фото скопировано", "Photo copied");
    }

    // The details window

    public static String messageId() {
        return pick("ID сообщения", "Message ID");
    }

    public static String sent() {
        return pick("Отправлено", "Sent");
    }

    public static String edited() {
        return pick("Изменено", "Edited");
    }

    public static String forwardedOriginalDate() {
        return pick("Переслано, исходная дата", "Forwarded, original date");
    }

    public static String senderId() {
        return pick("ID отправителя", "Sender ID");
    }

    public static String chatId() {
        return pick("ID чата", "Chat ID");
    }

    public static String views() {
        return pick("Просмотры", "Views");
    }

    public static String forwards() {
        return pick("Пересылки", "Forwards");
    }

    public static String file() {
        return pick("Файл", "File");
    }

    public static String fileSize() {
        return pick("Размер", "Size");
    }

    /** Where Telegram's data center is; null for one that is not known. */
    public static String dcCity(int dc) {
        switch (dc) {
            case 1:
            case 3:
                return pick("Майами", "Miami");
            case 2:
            case 4:
                return pick("Амстердам", "Amsterdam");
            case 5:
                return pick("Сингапур", "Singapore");
            default:
                return null;
        }
    }

    public static String accountCreatedTitle() {
        return pick("Когда создан аккаунт", "When the account was created");
    }

    /** {@code month} from 1. */
    public static String accountCreated(String name, int month, int year) {
        final String[] ru = {"январе", "феврале", "марте", "апреле", "мае", "июне", "июле", "августе", "сентябре", "октябре", "ноябре", "декабре"};
        final String[] en = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};
        return pick(name + " создал(а) аккаунт в " + ru[month - 1] + " " + year, "Account created " + en[month - 1] + " " + year);
    }

    /** {@code country} null: an anonymous number. {@code date} 0: Telegram says it now, otherwise when it said so last. */
    public static String phoneCountry(String country, int date) {
        final String text = country == null ? pick("Анонимный номер", "Anonymous number") : pick("Страна номера: " + country, "Phone number country: " + country);
        if (date == 0) {
            return text;
        }
        final String day = new java.text.SimpleDateFormat(pick("d MMM yyyy", "MMM d, yyyy"), isRussian() ? new Locale("ru") : Locale.US).format(new java.util.Date(date * 1000L));
        return text + pick(" (по данным от " + day + ")", " (as of " + day + ")");
    }

    public static String fileDc() {
        return pick("DC файла", "File DC");
    }

    // Last seen: Russian and English of our own, another language of the official words

    private static boolean isRussianOrEnglish() {
        final Locale locale = LocaleController.getInstance().getCurrentLocale();
        return isRussian() || locale == null || "en".equalsIgnoreCase(locale.getLanguage());
    }

    private static String russianPlural(int count, String one, String few, String many) {
        final int tens = count % 100;
        final int units = count % 10;
        if (units == 1 && tens != 11) {
            return one;
        }
        return units >= 2 && units <= 4 && (tens < 12 || tens > 14) ? few : many;
    }

    public static String lastSeenJustNow() {
        if (!isRussianOrEnglish()) {
            return LocaleController.formatString(R.string.LastSeenFormatted, LocaleController.getString(R.string.LessMinuteAgo));
        }
        return pick("был(а) только что", "last seen just now");
    }

    public static String lastSeenMinutesAgo(int minutes) {
        if (!isRussianOrEnglish()) {
            return LocaleController.formatString(R.string.LastSeenFormatted, LocaleController.formatPluralString("MinutesAgo", minutes));
        }
        return pick("был(а) " + minutes + " " + russianPlural(minutes, "минуту", "минуты", "минут") + " назад",
                "last seen " + minutes + (minutes == 1 ? " minute ago" : " minutes ago"));
    }

    public static String lastSeenHoursAgo(int hours) {
        if (!isRussianOrEnglish()) {
            return LocaleController.formatString(R.string.LastSeenFormatted, LocaleController.formatPluralString("HoursAgo", hours));
        }
        return pick("был(а) " + hours + " " + russianPlural(hours, "час", "часа", "часов") + " назад",
                "last seen " + hours + (hours == 1 ? " hour ago" : " hours ago"));
    }

    // --- TGHub Sync ---

    public static String sync() {
        return pick("Sync",
                "Sync");
    }

    public static String syncAbout() {
        return pick("Сохранённые сообщения, медиа и настройки TGHub будут одинаковы на всех ваших устройствах. Всё шифруется на устройстве: сервер видит только размеры и время.",
                "Saved messages, media and TGHub settings will be the same on all your devices. Everything is encrypted on the device: the server sees only sizes and times.");
    }

    public static String syncPasteLink() {
        return pick("Вставить ссылку",
                "Paste Link");
    }

    public static String syncPasteLinkInfo() {
        return pick("Нужна ссылка от владельца сервера Sync. Нажмите на неё в чате или вставьте здесь.",
                "You need a link from the owner of a Sync server. Tap it in a chat or paste it here.");
    }

    public static String syncNoLink() {
        return pick("В буфере обмена нет ссылки Sync.",
                "There is no Sync link in the clipboard.");
    }

    public static String syncBadLink() {
        return pick("Эта ссылка Sync повреждена. Попросите новую у владельца сервера.",
                "This Sync link is damaged. Ask the owner of the server for a new one.");
    }

    public static String syncConnectQuestion() {
        return pick("Подключиться к серверу Sync?",
                "Connect to this Sync server?");
    }

    public static String syncFirstDevice() {
        return pick("Это моё первое устройство",
                "This is my first device");
    }

    public static String syncFurtherDevice() {
        return pick("У меня уже есть Sync на другом устройстве",
                "I already use Sync on another device");
    }

    public static String syncStatusConnecting() {
        return pick("Подключение…",
                "Connecting…");
    }

    public static String syncStatusSynced() {
        return pick("Синхронизировано",
                "Up to date");
    }

    public static String syncStatusSyncing() {
        return pick("Синхронизация…",
                "Syncing…");
    }

    public static String syncStatusUnreachable() {
        return pick("Нет связи с сервером",
                "Server unreachable");
    }

    public static String syncStatusStopped() {
        return pick("Остановлено",
                "Stopped");
    }

    public static String syncStatus() {
        return pick("Состояние",
                "Status");
    }

    public static String syncProxy() {
        return pick("Sync не работает через MTProto-прокси. Выключите прокси или используйте SOCKS5.",
                "Sync does not work through an MTProto proxy. Turn it off or use SOCKS5.");
    }

    public static String syncConnectDevice() {
        return pick("Подключить устройство",
                "Connect a Device");
    }

    public static String syncDevices() {
        return pick("Устройства",
                "Devices");
    }

    public static String syncUploadMedia() {
        return pick("Отправлять медиа",
                "Upload Media");
    }

    public static String syncWifiOnly() {
        return pick("Только по Wi-Fi",
                "Wi-Fi Only");
    }

    public static String syncLoadByItself() {
        return pick("Загружать фото и голосовые сами",
                "Auto-Download Photos and Voice");
    }

    public static String syncUsed() {
        return pick("Занято на сервере",
                "Used on the Server");
    }

    public static String syncServer() {
        return pick("Сервер",
                "Server");
    }

    public static String syncDisconnectThis() {
        return pick("Отключить это устройство",
                "Disconnect This Device");
    }

    public static String syncDisconnectThisInfo() {
        return pick("Всё сохранённое останется на этом устройстве. Остальные устройства продолжат работать.",
                "Everything saved stays on this device. Your other devices go on as before.");
    }

    /** Before this device leaves: what goes for good. */
    public static String syncErasedWillGo(int count) {
        return pick("Записей, стёртых на других устройствах за последние 7 дней: " + count + ". Они удалятся",
                "Records erased on your other devices in the last 7 days: " + count + ". They will be deleted") + ".";
    }

    public static String syncRestoreAndDisconnect() {
        return pick("Вернуть их и отключить",
                "Restore Them and Disconnect");
    }

    public static String syncAgePaused() {
        return pick("Очистка по срокам остановлена. Проверьте сроки хранения",
                "Clean-up by age is paused. Check how long messages are kept");
    }

    public static String syncAgeKeep() {
        return pick("Оставить эти сроки",
                "Keep These Terms");
    }

    public static String syncAgeChange() {
        return pick("Изменить",
                "Change");
    }

    /** Another device says that the Telegram session of this one has ended: only then may a new device disconnect others. */
    public static String syncRemovedEnded(String device, String other) {
        return pick("Устройство «" + device + "» отключено от Sync, потому что его сеанс Telegram будто бы завершён. Отключило: " + other + ". Проверьте в «Настройки → Устройства», что сеанса там правда нет.",
                "The device “" + device + "” was disconnected from Sync by " + other + ", which says that its Telegram session has ended. Check in Settings → Devices that it is really gone.");
    }

    public static String syncUnknownDevice() {
        return pick("неизвестное",
                "an unknown device");
    }

    public static String syncDisconnect() {
        return pick("Отключить",
                "Disconnect");
    }

    public static String syncLeaving() {
        return pick("Sync отключается…",
                "Disconnecting Sync…");
    }

    public static String syncCodeInfo() {
        return pick("Введите этот код в TGHub на новом устройстве: Настройки → TGHub → Sync",
                "Enter this code in TGHub on the new device: Settings → TGHub → Sync");
    }

    public static String syncCodeWait() {
        return pick("Получение кода…",
                "Getting a code…");
    }

    public static String syncNewCode() {
        return pick("Новый код",
                "New Code");
    }

    public static String syncAsks() {
        return pick("Подключить это устройство к вашей истории?",
                "Connect this device to your history?");
    }

    public static String syncAsksInfo() {
        return pick("Оно сможет читать всё, что сохранено в Sync. Сверьте название и время входа.",
                "It will be able to read everything saved in Sync. Check its name and login time.");
    }

    public static String syncConnect() {
        return pick("Подключить",
                "Connect");
    }

    public static String syncDecline() {
        return pick("Отклонить",
                "Decline");
    }

    public static String syncPaired() {
        return pick("Устройство подключено.",
                "The device is connected.");
    }

    public static String syncEnterCode() {
        return pick("Введите код с подключённого устройства",
                "Enter the code from a connected device");
    }

    public static String syncWaitApproval() {
        return pick("Подтвердите подключение на другом устройстве.",
                "Confirm the connection on the other device.");
    }

    public static String syncWrongCode() {
        return pick("Неверный код. Попросите новый код на подключённом устройстве.",
                "Wrong code. Get a new one on the connected device.");
    }

    public static String syncTooManyAttempts() {
        return pick("Код не подошёл три раза. Если вы не ошибались, кто-то может вмешиваться в связь с сервером.",
                "The code failed three times. If you made no mistake, somebody may be interfering with the connection.");
    }

    public static String syncAnyway() {
        return pick("Всё равно показать код",
                "Show a Code Anyway");
    }

    public static String syncTimeout() {
        return pick("Время действия кода вышло. Нужен новый код.",
                "The code has expired. A new one is needed.");
    }

    public static String syncRefused() {
        return pick("Подключение отклонено на другом устройстве.",
                "The connection was declined on the other device.");
    }

    public static String syncTooManyDevices() {
        return pick("Подключено слишком много устройств. Сначала отключите одно из них.",
                "Too many devices are connected. Disconnect one of them first.");
    }

    public static String syncThisDevice() {
        return pick("Это устройство",
                "This device");
    }

    public static String syncSessionEnded() {
        return pick("Его сеанс Telegram завершён",
                "Its Telegram session has ended");
    }

    public static String syncDeviceDisconnected() {
        return pick("Отключено",
                "Disconnected");
    }

    public static String syncRevoke() {
        return pick("Отключить от Sync",
                "Disconnect from Sync");
    }

    public static String syncRevokeInfo() {
        return pick("Устройство перестанет получать новое. То, что оно уже получило, останется на нём.",
                "It will stop receiving anything new. What it already has stays on it.");
    }

    public static String syncStolen() {
        return pick("Устройство украдено или потеряно",
                "The device was stolen or lost");
    }

    public static String syncLastHad() {
        return pick("Когда оно было у вас в последний раз?",
                "When did you last have it?");
    }

    public static String syncLastHadInfo() {
        return pick("Всё, что оно записало после этого, будет отменено на всех устройствах.\n\nОтключить устройство можно в любое время. Отменить всё, что оно записало, получится только в течение 7 дней после кражи.",
                "Everything it wrote after that will be undone on all devices.\n\nYou can disconnect the device at any time. Everything it wrote can be undone only within 7 days of the theft.");
    }

    public static String syncRevokeFailed() {
        return pick("Не удалось отключить устройство. Попробуйте ещё раз.",
                "Could not disconnect the device. Try again.");
    }

    public static String syncEndSession() {
        return pick("Завершите и его сеанс Telegram: Настройки → Устройства.",
                "End its Telegram session too: Settings → Devices.");
    }

    public static String syncTooYoung() {
        return pick("Это устройство подключено меньше суток и пока не может отключать другие.",
                "This device was connected less than a day ago and cannot disconnect others yet.");
    }

    public static String syncTooYoungToConnect() {
        return pick("Это устройство подключено меньше суток и пока не может подключать другие. Получите код на устройстве, с которого вы начали Sync, или подождите.",
                "This device was connected less than a day ago and cannot connect others yet. Get the code on the device you started Sync with, or wait.");
    }

    public static String syncUndoTomorrow() {
        return pick("Устройство отключено. Отменить то, что оно записало, можно будет через сутки после подключения этого устройства: Устройства → Отключённые.",
                "The device is disconnected. What it wrote can be undone a day after this device was connected: Devices → Disconnected.");
    }

    public static String syncDisconnectedDevices() {
        return pick("Отключённые",
                "Disconnected");
    }

    public static String syncPending() {
        return pick("Отключается",
                "Being disconnected");
    }

    public static String syncStolenLater() {
        return pick("уже отключено. Если его украли или потеряли, можно отменить то, что оно записало.",
                "already disconnected. If it was stolen or lost, what it wrote can be undone.");
    }

    public static String syncTermsRight() {
        return pick("Всё верно",
                "That Is Right");
    }

    public static String syncTermsForever() {
        return pick("Хранить всегда",
                "Keep Forever");
    }

    private static String syncTerm(long days) {
        return days == 0 ? pick("всегда", "forever") : pick(days + " дн.", days + (days == 1 ? " day" : " days"));
    }

    /** After a stolen device was disconnected: a term it had made longer stays. */
    public static String syncCheckTerms(long copies, long media) {
        return pick("Проверьте, сколько сервер хранит сохранённое: сообщения — " + syncTerm(copies) + ", медиа — " + syncTerm(media) + ". Отключённое устройство могло это изменить. Новый срок действует через неделю.",
                "Check how long the server keeps what is saved: messages — " + syncTerm(copies) + ", media — " + syncTerm(media) + ". The disconnected device may have changed that. A new term takes effect after a week.");
    }

    /** What has happened to the recovery key ({@code Output.Event.KEY_...}). {@code devices}: who did it, empty if not known. */
    public static String syncRecovery(int change, String devices) {
        final String by = devices.isEmpty() ? "" : " (" + devices + ")";
        switch (change) {
            case Output.Event.KEY_SET:
            case Output.Event.KEY_REPLACED:
                return pick("Для вашего Sync " + (change == Output.Event.KEY_SET ? "добавлен" : "заменён") + " резервный ключ" + by + ". Это были вы? С ним можно читать новые записи и отключать устройства. Если это не вы, откройте «Устройства» и отключите это устройство как украденное.",
                        "A recovery key was " + (change == Output.Event.KEY_SET ? "added to" : "replaced in") + " your Sync" + by + ". Was it you? Whoever has it can read new records and disconnect devices. If it was not you, open “Devices” and disconnect that device as stolen.");
            case Output.Event.KEY_DROPPED:
                return pick("Резервный ключ Sync удалён" + by + ".", "The recovery key of Sync was removed" + by + ".");
            default:
                return pick("Резервный ключ, который добавило отключённое устройство" + by + ", больше не действует.",
                        "The recovery key that the disconnected device" + by + " had added is no longer valid.");
        }
    }

    public static String syncTryAgain() {
        return pick("Попробовать ещё раз",
                "Try Again");
    }

    public static String syncTryAgainConfirm() {
        return pick("Продолжайте, только если владелец сервера объяснил, что произошло.",
                "Go on only if the owner of the server has explained what happened.");
    }

    public static String syncCodeUnavailable() {
        return pick("Сейчас код получить нельзя. Проверьте связь с сервером и попробуйте ещё раз.",
                "A code cannot be made now. Check the connection to the server and try again.");
    }

    public static String syncNoTelegram() {
        return pick("Telegram не сообщил, как называется этот сеанс. Проверьте связь и попробуйте ещё раз.",
                "Telegram did not say how this session is listed. Check the connection and try again.");
    }

    public static String syncAlreadyConnected() {
        return pick("Sync уже подключён. Чтобы перейти на другой сервер, сначала отключите это устройство.",
                "Sync is already connected. To use another server, disconnect this device first.");
    }

    public static String syncCannotRun() {
        return pick("Не удалось подключиться. Попробуйте ещё раз.",
                "Could not connect. Try again.");
    }

    public static String syncNeedsInvitation() {
        return pick("Для первого устройства нужна ссылка-приглашение от владельца сервера.",
                "The first device needs an invitation link from the owner of the server.");
    }

    public static String turnGhostModeOffQuestion() {
        return pick("Выключить режим призрака?",
                "Turn off Ghost Mode?");
    }

    public static String turnGhostOptionOffQuestion(String option) {
        return pick("Выключить «" + option + "»?",
                "Turn off “" + option + "”?");
    }

    public static String ghostOffHere() {
        return pick("Только на этом устройстве",
                "Only on This Device");
    }

    public static String ghostOffEverywhere() {
        return pick("На всех устройствах",
                "On All Devices");
    }

    public static String syncGhostTurnedOff() {
        return pick("Режим призрака выключен с другого устройства",
                "Ghost Mode was turned off from another device");
    }

    public static String syncGhostKeep() {
        return pick("Оставить здесь",
                "Keep On Here");
    }

    public static String syncGhostChanged() {
        return pick("Режим призрака изменён на другом устройстве",
                "Ghost Mode was changed on another device");
    }

    public static String syncFileOnServer() {
        return pick("На сервере Sync. Нажмите, чтобы загрузить",
                "On the Sync server. Tap to download");
    }

    public static String syncFileLoading() {
        return pick("Загрузка с сервера Sync…",
                "Downloading from the Sync server…");
    }

    public static String syncFileGone() {
        return pick("Файла больше нет на этом устройстве",
                "The file is no longer on this device");
    }

    public static String syncPhotoInPart() {
        return pick("Фото загрузилось не полностью",
                "The photo was not downloaded completely");
    }

    public static String syncFileElsewhere() {
        return pick("Файл остался на другом устройстве",
                "The file is on another device");
    }

    public static String syncEverywhere() {
        return pick("На всех устройствах",
                "On all devices");
    }

    public static String syncOnlyHere() {
        return pick("Только на этом",
                "Only on this one");
    }

    public static String syncEverywhereInfo() {
        return pick("На остальных устройствах это пропадёт, когда они выйдут на связь.",
                "On your other devices it will disappear once they are online.");
    }

    public static String syncCreateAnew() {
        return pick("Создать Sync заново",
                "Set Up Sync Again");
    }

    public static String syncConnectByCode() {
        return pick("Подключиться по коду",
                "Connect with a Code");
    }

    /** Until when a code is valid. */
    public static String syncCodeUntil(String time) {
        return pick("Код действует до " + time, "The code is valid until " + time);
    }

    /** Why a device could not be connected ({@code Output.Event.FAILED_...}). */
    public static String syncPairingFailed(int reason) {
        switch (reason) {
            case Output.Event.FAILED_CODE:
                return syncWrongCode();
            case Output.Event.FAILED_TIMEOUT:
                return syncTimeout();
            case Output.Event.FAILED_REFUSED:
                return syncRefused();
            case Output.Event.FAILED_SUSPICIOUS:
                return syncTooManyAttempts(); // the third failure in a row
            case Output.Event.FAILED_FULL:
                return syncTooManyDevices();
            default:
                return syncCodeUnavailable();
        }
    }

    /** Why Sync has stopped ({@code Output.Event.STOP_...}). */
    public static String syncStopped(int reason, String device) {
        switch (reason) {
            case Output.Event.STOP_REMOVED:
                return pick("Это устройство отключено от Sync. Всё сохранённое осталось здесь. Если отключали не вы, создайте Sync заново и завершите чужие сеансы Telegram.",
                        "This device was disconnected from Sync. Everything saved is still here. If it was not you, set up Sync again and end the other Telegram sessions.");
            case Output.Event.STOP_LOG_LOST:
                return pick("На сервере больше нет записей этого устройства. Всё сохранённое осталось здесь. Подключите устройство заново.",
                        "The server no longer has this device's records. Everything saved is still here. Connect the device again.");
            case Output.Event.STOP_LOG_FORK:
                if (device.isEmpty()) {
                    break;
                }
                return pick("Записи устройства «" + device + "» пришли в двух разных видах: его данные скопировали, или сервер показывает разное. Синхронизация остановлена, сохранённое на месте. Отключите это устройство и подключите его заново. Если это не помогло, свяжитесь с владельцем сервера.",
                        "The records of the device “" + device + "” have come in two different forms: its data was copied, or the server shows different things. Sync has stopped; what is saved is safe. Disconnect this device and connect it again. If that does not help, contact the owner of the server.");
        }
        return pick("Сервер показывает устройствам разное. Синхронизация остановлена, сохранённое на месте. Свяжитесь с владельцем сервера.",
                "The server shows devices different things. Sync has stopped; what is saved is safe. Contact the owner of the server.");
    }

    /**
     * {@code devices}: after whose disconnecting, empty if that is not known. Not that these had written the records: now and
     * then honest old ones are among them.
     */
    public static String syncGone(int count, String devices) {
        return pick("Скрыто записей: " + count + (devices.isEmpty() ? "" : " — после отключения: " + devices) + ". Посмотрите их перед удалением: среди них могут быть и ваши",
                "Hidden records: " + count + (devices.isEmpty() ? "" : ", after disconnecting: " + devices) + ". Look at them before deleting: some may be your own");
    }

    public static String syncShowHidden() {
        return pick("Посмотреть скрытое",
                "Show What Is Hidden");
    }

    public static String syncHiddenTitle() {
        return pick("Скрытые записи",
                "Hidden Records");
    }

    public static String syncHiddenFooter() {
        return pick("Нажмите на запись, чтобы вернуть или удалить её.",
                "Tap a record to bring it back or delete it.");
    }

    public static String syncHiddenNone() {
        return pick("Скрытых записей нет.",
                "There are no hidden records.");
    }

    public static String syncHiddenMedia() {
        return pick("Медиа",
                "Media");
    }

    public static String syncHiddenChat() {
        return pick("Неизвестный чат",
                "Unknown chat");
    }

    public static String syncHiddenBy(String devices) {
        return pick("После отключения: " + devices,
                "After disconnecting: " + devices);
    }

    public static String syncHiddenMore(int count) {
        return pick("И ещё записей: " + count,
                "More records: " + count);
    }

    public static String syncDeleteHiddenInfo() {
        return pick("Запись будет удалена с этого устройства. Вернуть её здесь будет нельзя.",
                "The record will be deleted from this device. It cannot be brought back here.");
    }

    public static String syncTakeBack() {
        return pick("Вернуть",
                "Bring back");
    }

    public static String syncDeleteGone() {
        return pick("Удалить",
                "Delete");
    }

    public static String syncDeleteGoneInfo() {
        return pick("Скрытые записи будут удалены с этого устройства. Вернуть их здесь будет нельзя.",
                "The hidden records will be deleted from this device. They cannot be brought back here.");
    }

    public static String syncLeavingInfo() {
        return pick("Отключение… Сначала отправляется то, что ещё не ушло на сервер.",
                "Disconnecting… What has not reached the server yet is sent first.");
    }

    /**
     * What the user should know ({@code Output.Event.WARN_...}). {@code devices}: whom it is about, empty if that is not
     * known; {@code date}: its moment in words, or null.
     */
    // --- Sync: state and diagnostics (docs/spec/sync-clients.md, "Состояние и диагностика") ---

    public static String syncLast() {
        return pick("Последняя синхронизация",
                "Last synced");
    }

    public static String syncNever() {
        return pick("ещё не было",
                "never");
    }

    /** {@code day}: null for today. */
    public static String syncWhen(String day, String time) {
        return pick(day == null ? "сегодня в " + time : day + ", " + time,
                day == null ? "today at " + time : day + ", " + time);
    }

    public static String syncFiles(int files) {
        return pick("файлов " + files,
                files + (files == 1 ? " file" : " files"));
    }

    public static String syncRecordsAndFiles(long records, int files) {
        return pick("записей " + records + ", " + syncFiles(files),
                records + (records == 1 ? " record, " : " records, ") + syncFiles(files));
    }

    /** {@code limit}: null if there is none. */
    public static String syncUsedOf(String used, String limit) {
        return pick(limit == null ? used : used + " из " + limit,
                limit == null ? used : used + " of " + limit);
    }

    public static String diagnostics() {
        return pick("Диагностика",
                "Diagnostics");
    }

    public static String diagnosticsMedia() {
        return pick("Медиа на сервере",
                "Media on the server");
    }

    public static String diagnosticsTexts() {
        return pick("Тексты на сервере",
                "Texts on the server");
    }

    public static String diagnosticsUpload() {
        return pick("Ждут отправки",
                "Waiting to upload");
    }

    public static String diagnosticsDownload() {
        return pick("Ждут загрузки",
                "Waiting to download");
    }

    public static String diagnosticsError() {
        return pick("Последняя ошибка",
                "Last error");
    }

    public static String diagnosticsCore() {
        return pick("Версия ядра Sync",
                "Sync core version");
    }

    public static String diagnosticsApp() {
        return pick("Версия TGHub",
                "TGHub version");
    }

    public static String diagnosticsSystem() {
        return pick("Система",
                "System");
    }

    public static String diagnosticsNow() {
        return pick("Время",
                "Time");
    }

    public static String diagnosticsWarnings() {
        return pick("Предупреждения",
                "Warnings");
    }

    public static String diagnosticsCopy() {
        return pick("Скопировать диагностику",
                "Copy Diagnostics");
    }

    public static String diagnosticsCopyInfo() {
        return pick("В копии нет адреса сервера, ключей, имён, ID и текстов сообщений.",
                "The copy has no server address, keys, names, IDs or message texts.");
    }

    public static String syncNoError() {
        return pick("не было",
                "none");
    }

    public static String onOff(boolean on) {
        return pick(on ? "вкл." : "выкл.",
                on ? "on" : "off");
    }

    /** {@code kind}: of {@link Progress}. */
    public static String syncError(int kind) {
        switch (kind) {
            case Progress.NO_NETWORK:
                return pick("нет сети", "no network");
            case Progress.NO_ANSWER:
                return pick("сервер не отвечает", "the server does not respond");
            case Progress.REFUSED:
                return pick("сервер отказал в подключении", "the server refused the connection");
            case Progress.NOT_SECURE:
                return pick("защищённое соединение не установлено", "no secure connection was made");
            case Progress.NO_ROOM:
                return pick("место на сервере закончилось", "the server is out of space");
            case Progress.FILE:
                return pick("не удалось прочитать или записать файл на устройстве", "a file on this device could not be read or written");
            default:
                return pick("другое", "other");
        }
    }

    public static String syncWarning(int reason, String devices, String date) {
        final String device = devices.isEmpty() ? pick("другое устройство", "another device") : devices;
        switch (reason) {
            case Output.Event.WARN_SERVER:
                return pick("Отвечает не тот сервер, к которому вы подключались, или его версия не подходит. Обновите TGHub или спросите владельца сервера.",
                        "The server that answers is not the one you connected to, or its version does not match. Update TGHub or ask the owner of the server.");
            case Output.Event.WARN_RESTORED:
                if (date != null) {
                    return pick("Сервер восстановлен из копии от " + date + ". Проверьте список устройств и то, что удаляли после этого.",
                            "The server was restored from a backup of " + date + ". Check the devices and what you have deleted since.");
                }
                return pick("Сервер восстановлен из копии. Проверьте список устройств и то, что удаляли недавно.",
                        "The server was restored from a backup. Check the devices and what you have deleted lately.");
            case Output.Event.WARN_NO_ROOM:
                return pick("На сервере закончилось место. Новое ждёт на этом устройстве.",
                        "The server is out of space. New records wait on this device.");
            case Output.Event.WARN_DENIED:
                return pick("Владелец сервера закрыл доступ.",
                        "The owner of the server has closed the access.");
            case Output.Event.WARN_INVITE_GONE:
                return pick("Приглашение уже использовано или больше не действует. Попросите новую ссылку у владельца сервера и вставьте её здесь: сохранённое на месте и отправится само. Если Sync уже есть на другом устройстве, подключитесь по коду с него.",
                        "The invitation has been used or is no longer valid. Ask the owner of the server for a new link and paste it here: what is saved is safe and will be sent by itself. If you already use Sync on another device, connect with a code from it.");
            case Output.Event.WARN_WITHHELD:
                return pick("Сервер не отдаёт часть записей (" + device + "). Спросите владельца сервера.",
                        "The server keeps back some records (" + device + "). Ask the owner of the server.");
            case Output.Event.WARN_SILENT:
                return pick("Уже две недели ничего не приходило: " + device + ". Если оно вам больше не нужно, отключите его.",
                        "Nothing has come for two weeks from: " + device + ". If you no longer use it, disconnect it.");
            case Output.Event.WARN_NOT_UNDERSTOOD:
                return pick("Часть новых записей понятна только новой версии. Обновите TGHub на этом устройстве.",
                        "Some new records need a newer version. Update TGHub on this device.");
            case Output.Event.WARN_NOT_REMOVED:
                return pick("Не удалось отключить: " + device + ". Попробуйте ещё раз.",
                        "Could not disconnect: " + device + ". Try again.");
            case Output.Event.WARN_NO_SNAPSHOT:
                return pick("Более старые сообщения пока не удаётся получить с сервера. TGHub попробует ещё раз.",
                        "Older messages cannot be read from the server yet. TGHub will try again.");
            case Output.Event.WARN_CLOCK:
                return pick("Время не сходится: одна из записей помечена будущим, или часы этого устройства спешат. Проверьте часы на своих устройствах. Пока они спешат, Sync ничего не отправляет и не получает.",
                        "The times do not match: a record is dated in the future, or the clock of this device is fast. Check the clocks of your devices. While they are fast, Sync neither sends nor receives.");
            case Output.Event.WARN_UNREADABLE:
                return pick("Часть записей не удалось прочитать: " + device + ". Возможно, их прочитают другие ваши устройства.",
                        "Some records could not be read: " + device + ". Your other devices may be able to read them.");
            case Output.Event.WARN_STILL_COUNTS:
                return pick("Устройство отключено (" + device + "), но отменить всё, что оно записало, не удалось. Проверьте настройки TGHub и последние удаления. Если его украли меньше недели назад, укажите то же время на другом своём устройстве: Sync → Устройства → Отключённые.",
                        "The device is disconnected (" + device + "), but not everything it wrote could be undone. Check the TGHub settings and the latest deletions. If it was stolen less than a week ago, name the same time on another of your devices: Sync → Devices → Disconnected.");
            case Output.Event.WARN_ALSO_REMOVED:
                return pick("Вместе с украденным отключены устройства, которые оно подключило: " + device + ". Если среди них есть ваше, подключите его заново.",
                        "Disconnected together with the stolen device, because it had connected them: " + device + ". If one of them is yours, connect it again.");
            case Output.Event.WARN_NOTHING_SINCE:
                return pick("Устройство отключено (" + device + "). После указанного времени оно, насколько известно, ничего не записало: отменять было нечего. Если что-то всё же не так, укажите более раннее время: Устройства → Отключённые.",
                        "The device is disconnected (" + device + "). As far as is known it wrote nothing after that time, so there was nothing to undo. If something is wrong all the same, name an earlier time: Devices → Disconnected.");
            case Output.Event.WARN_CONTRADICTS:
                return pick("Сведения устройств расходятся: " + device + ". Спросите владельца сервера.",
                        "What the devices report does not match: " + device + ". Ask the owner of the server.");
            case Output.Event.WARN_LEFT_OUT:
                return pick("Это устройство не может читать новые записи: ему не передали доступ (" + device + "). Если вы об этом ничего не знаете, отключите то устройство.",
                        "This device cannot read new records: it was not given access to them (" + device + "). If you know nothing of this, disconnect that device.");
            case Output.Event.WARN_UNSENT:
                return pick("Часть записей осталась только на этом устройстве.",
                        "Some records stayed on this device only.");
            case Output.Event.WARN_NOT_CONNECTED:
                return pick("Подключение к Sync на этом устройстве потеряно. Всё сохранённое осталось здесь. Подключите устройство заново.",
                        "The connection to Sync on this device was lost. Everything saved is still here. Connect the device again.");
            default:
                return pick("Sync сообщает о чём-то новом. Обновите TGHub.", "Sync reports something new. Update TGHub.");
        }
    }
}
