package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.telegram.messenger.R;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/** The application's own name in its texts, on the built-in languages. */
public class AppNameTest {

    private static final Pattern TELEGRAM = Pattern.compile("(?i)telegram|\u0422\u0435\u043b\u0435\u0433\u0440\u0430\u043c|\u062a\u064a\u0644\u064a|\ud154\ub808\uadf8\ub7a8");

    /** The service, other programs and what is in doubt: never in the list. */
    private static final String[] SERVICE = {
        "TelegramPremium", "TelegramStars", "TelegramBusiness", "TelegramPassport", "TelegramFaq", "TelegramFAQ",
        "AskAQuestion", "AskAQuestionInfo", "SessionsListInfo", "SentAppCode", "InviteText2", "NotificationContactJoined",
        "TermsOfService", "TelegramFeatures", "TelegramTones", "NoChats", "WearAuthTitle", "VoipRateCallAlert",
        "Gift2ExportTONUpdateRequiredText", "TelegramContacts_other", "MapPreviewProviderTelegram"
    };

    private static File resources() {
        final File here = new File("src/main/res");
        return here.isDirectory() ? here : new File("TMessagesProj/src/main/res");
    }

    private static Map<String, String> strings(File folder) throws Exception {
        final Map<String, String> strings = new HashMap<>();
        final NodeList list = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new File(folder, "strings.xml")).getElementsByTagName("string");
        for (int i = 0; i < list.getLength(); i++) {
            strings.put(((Element) list.item(i)).getAttribute("name"), list.item(i).getTextContent());
        }
        return strings;
    }

    private static int id(String name) throws Exception {
        return R.string.class.getField(name).getInt(null);
    }

    @Test
    public void everyKeyExistsAndNamesTelegram() throws Exception {
        final Map<String, String> english = strings(new File(resources(), "values"));
        for (String name : TGHubAppName.names()) {
            assertTrue(name, english.containsKey(name));
            assertTrue(name, TELEGRAM.matcher(english.get(name)).find());
        }
    }

    @Test
    public void noTelegramIsLeftInTheListInAnyLanguage() throws Exception {
        int languages = 0;
        for (File folder : resources().listFiles((dir, name) -> name.startsWith("values"))) {
            if (!new File(folder, "strings.xml").exists()) {
                continue;
            }
            languages++;
            for (Map.Entry<String, String> entry : strings(folder).entrySet()) {
                final String name = entry.getKey(), text = entry.getValue(), where = folder.getName() + " " + name;
                if (!TGHubAppName.names().contains(name)) {
                    assertEquals(where, text, TGHubAppName.in(name, 0, text));
                    continue;
                }
                final String byName = TGHubAppName.in(name, 0, text);
                assertEquals(where, byName, TGHubAppName.in(null, id(name), text));
                if (!name.equals("ContactsPermissionAlert")) {
                    assertFalse(where + ": " + byName, TELEGRAM.matcher(byName).find());
                }
                assertEquals(where, placeholders(text), placeholders(byName));
            }
        }
        assertTrue(languages >= 10);
    }

    private static String placeholders(String text) {
        return text.replaceAll("[^%$\\dsn*]|(?<![%$\\d])[sdn]", "").replaceAll("[^%$\\d]", "");
    }

    @Test
    public void theServiceKeepsItsName() {
        for (String name : SERVICE) {
            assertFalse(name, TGHubAppName.names().contains(name));
        }
        assertEquals("Telegram Premium", TGHubAppName.in("TelegramPremium", 0, "Telegram Premium"));
    }

    @Test
    public void onlyTheProgramInAMixedPhrase() {
        assertEquals("**TGHub** needs access. Synced with Telegram's cloud servers.",
            TGHubAppName.in("ContactsPermissionAlert", 0, "**Telegram** needs access. Synced with Telegram's cloud servers."));
        assertEquals("Anna **TGHubille** p\u00e4\u00e4sy. Telegramin pilvipalvelimille.",
            TGHubAppName.in("ContactsPermissionAlert", 0, "Anna **Telegramille** p\u00e4\u00e4sy. Telegramin pilvipalvelimille."));
        assertEquals("Telegram a b Telegram", TGHubAppName.in("ContactsPermissionAlert", 0, "Telegram a b Telegram"));
    }

    @Test
    public void linksAndEndings() {
        assertEquals("TGHub: telegram.org, https://telegram.org/dl, @Telegram, Telegram.org. TGHub.",
            TGHubAppName.in("UpdateAppAlert", 0, "Telegram: telegram.org, https://telegram.org/dl, @Telegram, Telegram.org. Telegram."));
        assertEquals("TGHub'\u0131n, TGHubnak, TGHub-\u0434\u044b, Telegram Premium",
            TGHubAppName.in("UpdateAppAlert", 0, "Telegram'\u0131n, Telegramnak, Telegram-\u0434\u044b, Telegram Premium"));
        assertEquals("TGHub %1$s", TGHubAppName.in("TelegramVersion", 0, "Telegram \u0434\u043b\u044f Android %1$s"));
        assertEquals(null, TGHubAppName.in("UpdateAppAlert", 0, null));
        assertEquals("Telegram", TGHubAppName.in(null, 0, "Telegram"));
    }
}
