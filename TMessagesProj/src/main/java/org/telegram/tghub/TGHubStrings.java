package org.telegram.tghub;

import org.telegram.messenger.LocaleController;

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
        return pick("Режим призрака, иконка приложения", "Ghost Mode, app icon");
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
        return pick("Сохранение сообщений", "Saving messages");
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
}
