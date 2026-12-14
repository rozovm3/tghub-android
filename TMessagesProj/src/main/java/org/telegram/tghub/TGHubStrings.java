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
            "Настройки этого аккаунта. Чтобы прочитать сообщения вручную, нажмите на сообщение и выберите «Прочитать»: будут прочитаны оно и всё, что выше. Секретные чаты читаются как обычно.",
            "Settings of this account. To mark messages as read, press a message and choose Read: it and everything above it is marked read. Secret chats are read as usual."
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
}
