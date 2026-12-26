package org.telegram.tghub;

import org.telegram.messenger.R;

import java.util.Collections;
import java.util.HashMap;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The application calls itself TGHub in its own texts (spec app-name.md). The texts come with Telegram's language
 * packs, so the name is put in when a text is read ({@code LocaleController.getStringV2}), for the built-in and the
 * downloaded language alike; the stored pack stays as the server sent it.
 *
 * <p>By a list of keys only: those where "Telegram" is this application (it opens, it is locked, it needs a permission,
 * its version). Where it is the service (account, cloud, Premium, "joined Telegram", another device's Telegram) the
 * text is not in the list and does not change.
 */
public final class TGHubAppName {

    private static final String NAME = "TGHub";

    private static final int EVERY = 1;
    /** Only the one in bold, which is the application; the other one is the service. */
    private static final int BOLD = 2;
    /** "Telegram for Android 1.2.3": the name and the version, whatever the language puts around. */
    private static final int VERSION = 3;

    /**
     * Telegram's name as the languages write it; an ending after it stays ("Telegramin"). Not in a link or a user name
     * ("telegram.org", "@telegram"), nor the name of a service or of another program.
     */
    private static final Pattern TELEGRAM = Pattern.compile(
        "(?<![\\p{L}\\d@/._-])Telegram(?![\\d_/]|\\.(?:org|me|dog)\\b|(?:\\*\\*)? (?:Premium|Stars?|Business|Passport|Ads|Desktop|Web|X)\\b)"
            + "|(?<!\\p{L})Т[еэ]леграмм?(?:ом|а|у|е)?(?!\\p{L})"
            + "|تيليجرام|تيليغرام|تيليقرام|تليجرام|تليغرام|تلجرام|تلغرام|تلگرام|텔레그램|טלגרם|टेलीग्राम");

    private static final HashMap<Integer, Integer> BY_ID = new HashMap<>();
    private static final HashMap<String, Integer> BY_NAME = new HashMap<>();

    static {
        // hidden notifications, contacts and calls
        add("NotificationHiddenName", R.string.NotificationHiddenName);
        add("NotificationHiddenChatName", R.string.NotificationHiddenChatName);
        add("SecretChatName", R.string.SecretChatName);
        add("VoipInCallBranding", R.string.VoipInCallBranding);
        add("VoipInVideoCallBranding", R.string.VoipInVideoCallBranding);
        add("VoipInConferenceCallBranding", R.string.VoipInConferenceCallBranding);
        add("VoipInCallBrandingWithName", R.string.VoipInCallBrandingWithName);
        add("VoipInVideoCallBrandingWithName", R.string.VoipInVideoCallBrandingWithName);
        add("VoipOutgoingCall", R.string.VoipOutgoingCall);
        add("CallViaTelegram", R.string.CallViaTelegram);
        add("VoiceCallViaTelegram", R.string.VoiceCallViaTelegram);
        add("VideoCallViaTelegram", R.string.VideoCallViaTelegram);
        add("VoipErrorUnknown", R.string.VoipErrorUnknown);
        add("IncomingCallsSystemSettingDescription", R.string.IncomingCallsSystemSettingDescription);
        // permissions
        add("NotificationsPermissionAlertSubtitle", R.string.NotificationsPermissionAlertSubtitle);
        add("QRCodePermissionNoCameraWithHint", R.string.QRCodePermissionNoCameraWithHint);
        add("AllowReadCall", R.string.AllowReadCall);
        add("AllowReadCallAndLog", R.string.AllowReadCallAndLog);
        add("AllowReadCallLog", R.string.AllowReadCallLog);
        add("AllowFillNumber", R.string.AllowFillNumber);
        add("PermissionStorageWithHint", R.string.PermissionStorageWithHint);
        add("PermissionNoAudioWithHint", R.string.PermissionNoAudioWithHint);
        add("PermissionNoBluetoothWithHint", R.string.PermissionNoBluetoothWithHint);
        add("PermissionNoAudioVideoWithHint", R.string.PermissionNoAudioVideoWithHint);
        add("PermissionNoCameraWithHint", R.string.PermissionNoCameraWithHint);
        add("PermissionNoCameraMicVideo", R.string.PermissionNoCameraMicVideo);
        add("PermissionNoLocation", R.string.PermissionNoLocation);
        add("PermissionNoLocationStory", R.string.PermissionNoLocationStory);
        add("PermissionNoLocationFriends", R.string.PermissionNoLocationFriends);
        add("PermissionNoLocationNavigation", R.string.PermissionNoLocationNavigation);
        add("PermissionNoContactsSharing", R.string.PermissionNoContactsSharing);
        add("PermissionNoContactsSaving", R.string.PermissionNoContactsSaving);
        add("PermissionNoStorageAvatar", R.string.PermissionNoStorageAvatar);
        add("PermissionNoAudioStorageStory", R.string.PermissionNoAudioStorageStory);
        add("PermissionDrawAboveOtherApps", R.string.PermissionDrawAboveOtherApps);
        add("PermissionDrawAboveOtherAppsGroupCall", R.string.PermissionDrawAboveOtherAppsGroupCall);
        add("PermissionXiaomiLockscreen", R.string.PermissionXiaomiLockscreen);
        add("PermissionFSILockscreen", R.string.PermissionFSILockscreen);
        add("PermissionBackgroundLocation", R.string.PermissionBackgroundLocation);
        add("VoipNeedMicPermissionWithHint", R.string.VoipNeedMicPermissionWithHint);
        add("VoipNeedMicCameraPermissionWithHint", R.string.VoipNeedMicCameraPermissionWithHint);
        add("VoipNeedCameraPermission", R.string.VoipNeedCameraPermission);
        add("AgeVerificationNeedCameraPermission", R.string.AgeVerificationNeedCameraPermission);
        add("BotLocationPermissionRequestDeniedApp", R.string.BotLocationPermissionRequestDeniedApp);
        // updates and versions
        add("AppUpdate", R.string.AppUpdate);
        add("AppUpdateBeta", R.string.AppUpdateBeta);
        add("UpdateTelegram", R.string.UpdateTelegram);
        add("UpdateAppAlert", R.string.UpdateAppAlert);
        add("UnsupportedMedia2", R.string.UnsupportedMedia2);
        add("StoryUnsupported", R.string.StoryUnsupported);
        add("UnsupportedBlockMessage", R.string.UnsupportedBlockMessage);
        add("UnsupportedMessageMessage", R.string.UnsupportedMessageMessage);
        add("GiftOnchainErrorUnsupported", R.string.GiftOnchainErrorUnsupported);
        // passcode
        add("ChangePasscodeInfo", R.string.ChangePasscodeInfo);
        add("EnterYourPasscodeInfo", R.string.EnterYourPasscodeInfo);
        add("EnterYourTelegramPasscode", R.string.EnterYourTelegramPasscode);
        add("CreatePasscodeInfoPIN", R.string.CreatePasscodeInfoPIN);
        add("CreatePasscodeInfoPassword", R.string.CreatePasscodeInfoPassword);
        add("UnlockToUse", R.string.UnlockToUse);
        add("AppLocked", R.string.AppLocked);
        add("WalletAuthorizeTransactionPasscode", R.string.WalletAuthorizeTransactionPasscode);
        add("ScreenCaptureAlert", R.string.ScreenCaptureAlert);
        // storage and work of the application
        add("ImportImportingInfo", R.string.ImportImportingInfo);
        add("LiveLocationPausedText", R.string.LiveLocationPausedText);
        add("ProfilePopupNotificationInfo", R.string.ProfilePopupNotificationInfo);
        add("UpdateContactsMessage", R.string.UpdateContactsMessage);
        add("CreateNewThemeAlert", R.string.CreateNewThemeAlert);
        add("RoundVideoCompositionInfo", R.string.RoundVideoCompositionInfo);
        add("UseProxySponsorInfo", R.string.UseProxySponsorInfo);
        add("LowDiskSpaceMessage", R.string.LowDiskSpaceMessage);
        add("ClearingCacheDescription", R.string.ClearingCacheDescription);
        add("LocalDatabaseInfo", R.string.LocalDatabaseInfo);
        add("StorageUsageTelegram", R.string.StorageUsageTelegram);
        add("StorageUsageTelegramLess", R.string.StorageUsageTelegramLess);
        add("ClearTelegramCache", R.string.ClearTelegramCache);
        add("TelegramCacheSize", R.string.TelegramCacheSize);
        add("LocalDatabaseSize", R.string.LocalDatabaseSize);
        add("OptimizingTelegram", R.string.OptimizingTelegram);
        add("MigrateOldFolderDescription", R.string.MigrateOldFolderDescription);
        add("SdCardAlert", R.string.SdCardAlert);
        add("SdCardErrorDescription", R.string.SdCardErrorDescription);
        // the built-in browser
        add("OpenInTelegramBrowser", R.string.OpenInTelegramBrowser);
        add("BrowserSettingsCustomTabs", R.string.BrowserSettingsCustomTabs);
        add("BrowserSettingsNoCustomTabsInfo", R.string.BrowserSettingsNoCustomTabsInfo);
        add("BrowserSettingsEnableInfo", R.string.BrowserSettingsEnableInfo);
        add("BrowserSettingsCookiesInfo", R.string.BrowserSettingsCookiesInfo);
        add("BrowserExternalRestricted", R.string.BrowserExternalRestricted);
        // "**Telegram** needs access to your contacts … Telegram's cloud servers"
        add("ContactsPermissionAlert", R.string.ContactsPermissionAlert, BOLD);
        add("TelegramVersion", R.string.TelegramVersion, VERSION);
    }

    private TGHubAppName() {
    }

    private static void add(String name, int id) {
        add(name, id, EVERY);
    }

    private static void add(String name, int id, int how) {
        BY_ID.put(id, how);
        BY_NAME.put(name, how);
    }

    /** The text of a string, with the application's name in it. {@code name} may be null and {@code id} 0. Any thread. */
    public static String in(String name, int id, String text) {
        if (text == null) {
            return null;
        }
        Integer how = id == 0 ? null : BY_ID.get(id);
        if (how == null && name != null) {
            how = BY_NAME.get(name);
        }
        return how == null ? text : replace(text, how);
    }

    /** The strings of the list, for the test. */
    static Set<String> names() {
        return Collections.unmodifiableSet(BY_NAME.keySet());
    }

    private static String replace(String text, int how) {
        if (how == VERSION) {
            return text.contains("%1$s") ? NAME + " %1$s" : text;
        }
        final Matcher matcher = TELEGRAM.matcher(text);
        if (how == EVERY) {
            return matcher.replaceAll(NAME);
        }
        while (matcher.find()) {
            if (text.startsWith("**", matcher.start() - 2)) { // "**Telegram**", "**Telegramille**"
                return text.substring(0, matcher.start()) + NAME + text.substring(matcher.end());
            }
        }
        return text;
    }
}
