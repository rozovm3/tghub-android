package org.telegram.tghub;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.StatsController;

/** "Скачивать сразу" (spec docs/spec/media-download.md): new media is downloaded before its chat is opened. */
public final class TGHubMediaAhead {

    private TGHubMediaAhead() {
    }

    /** Whether Telegram's own auto-download is off altogether for the network of now. */
    static boolean isAutoDownloadOff(int account) {
        final DownloadController controller = DownloadController.getInstance(account);
        final int type = ApplicationLoader.getAutodownloadNetworkType();
        final DownloadController.Preset preset = type == StatsController.TYPE_WIFI ? controller.wifiPreset : type == StatsController.TYPE_ROAMING ? controller.roamingPreset : controller.mobilePreset;
        return !preset.enabled;
    }

    /** The settings were changed. */
    static void onSettings(int account) {
    }
}
