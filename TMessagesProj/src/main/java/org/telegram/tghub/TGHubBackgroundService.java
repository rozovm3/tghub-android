package org.telegram.tghub;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.LaunchActivity;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * Keeps the process while "Работать в фоне" is on ({@link TGHubBackground}), and sets the alarm for its connection
 * ({@link TGHubBackgroundConnection}). It does nothing else: the accounts are loaded as at any start without a screen,
 * and no interface is said to be open. One quiet notification that never changes and says nothing of accounts or
 * messages. {@code dumpsys activity service} shows what it costs.
 */
public class TGHubBackgroundService extends Service {

    private static final String CHANNEL = "tghub_background";
    private static final int NOTIFICATION = 909;
    private static final String TURN_OFF = "org.telegram.tghub.BACKGROUND_OFF";

    private static final String ALARM = "org.telegram.tghub.BACKGROUND_ALARM";
    /** Not exact: that would need a permission. In deep sleep the system allows one about every 9 minutes, or later. */
    private static final long EVERY = 10 * 60_000;

    private static volatile boolean running;

    static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            startForeground(NOTIFICATION, notification()); // of the type the manifest names
            running = true;
            TGHubBackgroundStats.onStart(System.currentTimeMillis());
        } catch (Exception e) {
            FileLog.e(e); // the system does not allow it now
            stopSelf();
            return;
        }
        ApplicationLoader.postInitApplication(); // takes long: only now
        try {
            // Registered here, not in the manifest: without the service nothing wakes the phone
            ContextCompat.registerReceiver(this, alarm, new IntentFilter(ALARM), ContextCompat.RECEIVER_NOT_EXPORTED);
            listening = true;
            setAlarm();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private boolean listening;

    private final BroadcastReceiver alarm = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (running && TGHubBackground.isOn()) {
                setAlarm();
                TGHubBackgroundConnection.onAlarm();
            }
        }
    };

    private PendingIntent alarmIntent() {
        return PendingIntent.getBroadcast(this, 0, new Intent(ALARM).setPackage(getPackageName()).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void setAlarm() {
        try {
            ((AlarmManager) getSystemService(ALARM_SERVICE)).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + EVERY, alarmIntent());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    protected void dump(FileDescriptor file, PrintWriter out, String[] args) {
        TGHubBackgroundConnection.print(out);
        TGHubBackgroundStats.printEnds(this, out);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && TURN_OFF.equals(intent.getAction())) {
            TGHubBackground.set(false);
        }
        if (!running || !TGHubBackground.isOn()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (listening) {
            listening = false;
            try {
                unregisterReceiver(alarm);
                ((AlarmManager) getSystemService(ALARM_SERVICE)).cancel(alarmIntent());
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        TGHubBackground.onEnded();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification notification() {
        if (Build.VERSION.SDK_INT >= 26) {
            // A channel of its own: the user can hide it without losing the others. Not IMPORTANCE_MIN: the system
            // would add a notification of its own.
            final NotificationChannel channel = new NotificationChannel(CHANNEL, TGHubStrings.background(), NotificationManager.IMPORTANCE_LOW);
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.enableLights(false);
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
        final Intent open = new Intent(this, LaunchActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Intent off = new Intent(this, TGHubBackgroundService.class).setAction(TURN_OFF);
        return new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(TGHubStrings.backgroundRunning())
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(new NotificationCompat.Action.Builder(0, TGHubStrings.backgroundTurnOff(),
                PendingIntent.getService(this, 0, off, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setAuthenticationRequired(true) // not by somebody who has only the locked phone
                .build())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .build();
    }
}
