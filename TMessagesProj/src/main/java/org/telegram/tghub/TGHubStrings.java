package org.telegram.tghub;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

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
        return pick("Удалённое сообщение остаётся в чате с меткой, прежние версии изменённых можно посмотреть в меню сообщения. Медиа копируется, только если оно уже скачано. Всё хранится только на этом устройстве.",
                "A deleted message stays in the chat with a mark; earlier versions of edited ones are in the message menu. Media is copied only if it is already downloaded. Everything stays on this device only.");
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
        return pick("Убрать все сохранённые удалённые сообщения этого чата? На сервер ничего не уходит.",
                "Remove all saved deleted messages of this chat? Nothing is sent to the server.");
    }

    public static String deleteForMeConfirm() {
        return pick("Убрать это сообщение из сохранённых? На сервер ничего не уходит.", "Remove this message from saved data? Nothing is sent to the server.");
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
}
