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

    public static String appIconDefault() {
        return pick("Основная", "Default");
    }

    public static String appIconStreaks() {
        return pick("Острые полосы", "Speed lines");
    }
}
