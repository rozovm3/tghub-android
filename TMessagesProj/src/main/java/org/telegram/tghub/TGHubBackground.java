package org.telegram.tghub;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.Components.ForegroundDetector;

import java.util.Locale;

/**
 * "Работать в фоне" (Settings ▸ TGHub ▸ "Поведение", docs/spec/background.md): {@link TGHubBackgroundService} keeps the
 * process, so that what is deleted and edited is saved and Sync goes on while TGHub is closed. A choice of this device:
 * Sync does not pass it on.
 *
 * <p>The application stays "paused" for Telegram ({@code ConnectionsManager.setAppPaused}): nobody sees "online". The
 * official "Keep-Alive Service" and "Background Connection" count as on meanwhile; what the user has chosen there is not
 * touched and holds again afterwards. How the connection stays: {@link TGHubBackgroundConnection}.
 */
public final class TGHubBackground {

    private static final String PREFERENCES = "tghub_background";
    private static final String KEY_ON = "on";
    /** The system may take its time to create the service: until then it is not asked again. */
    private static final long STARTING = 30_000;

    private static volatile Boolean on;
    private static boolean listening;
    private static long askedAt;

    private TGHubBackground() {
    }

    public static boolean isOn() {
        final Boolean known = on;
        if (known != null) {
            return known;
        }
        final Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return false;
        }
        return on = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_ON, false);
    }

    /** Interface thread. */
    public static void set(boolean value) {
        if (isOn() == value) {
            return;
        }
        on = value;
        ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, value).apply();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            final ConnectionsManager connections = ConnectionsManager.getInstance(account);
            connections.setPushConnectionEnabled(connections.isPushConnectionEnabled());
            TGHubBackgroundConnection.apply(account);
        }
        if (!value) {
            TGHubBackgroundStats.clear();
        }
        ApplicationLoader.startPushService();
        TGHubSync.onBackground();
    }

    /**
     * Starts or ends the service, as the switch says. Hook in {@code ApplicationLoader.startPushService}, before the
     * official service, whose start takes long: at every start of the process, after a reboot and an update of TGHub too.
     * If the system refuses, the switch stays on, and the next time the user opens TGHub it is tried again.
     */
    public static void update() {
        if (Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
            AndroidUtilities.runOnUIThread(TGHubBackground::update);
            return;
        }
        if (!listening && ForegroundDetector.getInstance() != null) {
            listening = true;
            ForegroundDetector.getInstance().addListener(new ForegroundDetector.Listener() {
                @Override
                public void onBecameForeground() {
                    update();
                }

                @Override
                public void onBecameBackground() {
                    update(); // the user may have logged in or out meanwhile
                }
            });
        }
        if (isOn() && hasAccount()) {
            start();
        } else if (TGHubBackgroundService.isRunning()) {
            ApplicationLoader.applicationContext.stopService(service());
        }
    }

    private static boolean hasAccount() {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            final UserConfig config = UserConfig.getInstance(account);
            config.loadConfig();
            if (config.isClientActivated()) {
                return true;
            }
        }
        return false;
    }

    private static Intent service() {
        return new Intent(ApplicationLoader.applicationContext, TGHubBackgroundService.class);
    }

    private static void start() {
        final long now = SystemClock.elapsedRealtime();
        if (TGHubBackgroundService.isRunning() || askedAt != 0 && now - askedAt < STARTING) {
            return;
        }
        final Context context = ApplicationLoader.applicationContext;
        try {
            try {
                // Enough while TGHub is on the screen or the system lets it start. It promises nothing: with
                // startForegroundService the system ends an application that is busy with its own start for 5 seconds.
                context.startService(service());
            } catch (IllegalStateException e) {
                if (Build.VERSION.SDK_INT < 26) {
                    throw e;
                }
                context.startForegroundService(service());
            }
            askedAt = now;
        } catch (Exception e) {
            FileLog.e(e); // not allowed now
        }
    }

    /** The service has ended, or could not become what it is for. */
    static void onEnded() {
        askedAt = 0;
    }

    // --- what the system and the manufacturer have against it ---

    /** Whether the system may stop TGHub to save the battery. */
    static boolean isRestricted() {
        try {
            final PowerManager power = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
            return !power.isIgnoringBatteryOptimizations(ApplicationLoader.applicationContext.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** The system's own question; the user decides. */
    @SuppressLint("BatteryLife")
    static void askUnrestricted(Activity activity) {
        if (!open(activity, new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, self()))) {
            open(activity, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    /** Whether the manufacturer has a list of its own of what may start by itself. */
    static boolean hasAutostart() {
        return autostart(Build.MANUFACTURER) != null;
    }

    static void openAutostart(Activity activity) {
        final String[] page = autostart(Build.MANUFACTURER);
        if (page == null || !open(activity, new Intent().setComponent(new ComponentName(page[0], page[1])))) {
            open(activity, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self()));
        }
    }

    /** The application and the screen where it is turned on, or null. The names are not official and may change. */
    static String[] autostart(String manufacturer) {
        switch (manufacturer == null ? "" : manufacturer.toLowerCase(Locale.US)) {
            case "tecno":
            case "tecno mobile limited":
            case "infinix":
            case "infinix mobility limited":
            case "itel":
            case "itel mobile limited":
                return new String[]{"com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"};
            case "xiaomi":
            case "redmi":
            case "poco":
                return new String[]{"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"};
            case "huawei":
                return new String[]{"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"};
            case "honor":
                return new String[]{"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"};
            case "oppo":
            case "realme":
            case "oneplus":
                return new String[]{"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"};
            case "vivo":
                return new String[]{"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"};
            default:
                return null;
        }
    }

    /** Whether an application can be locked in the list of recent ones, so that the phone closes it less readily. */
    static boolean hasRecentsLock() {
        return hasRecentsLock(Build.MANUFACTURER);
    }

    /** Tried on TECNO only; Honor describes such a lock itself, dontkillmyapp.com those of the others. */
    static boolean hasRecentsLock(String manufacturer) {
        switch (manufacturer == null ? "" : manufacturer.toLowerCase(Locale.US)) {
            case "tecno":
            case "tecno mobile limited":
            case "infinix":
            case "infinix mobility limited":
            case "itel":
            case "itel mobile limited":
            case "honor":
            case "xiaomi":
            case "redmi":
            case "poco":
            case "vivo":
            case "oneplus":
                return true;
            default:
                return false;
        }
    }

    private static Uri self() {
        return Uri.fromParts("package", ApplicationLoader.applicationContext.getPackageName(), null);
    }

    private static boolean open(Activity activity, Intent intent) {
        if (activity == null) {
            return false;
        }
        try {
            activity.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false; // not there on this phone, or not for others
        }
    }
}
