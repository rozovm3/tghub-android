package org.telegram.tghub;

import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextDetailCell;
import org.telegram.ui.Components.BulletinFactory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The month in which a person's account was created and the country of their phone number (spec docs/spec/interface.md,
 * "Дата создания аккаунта и город DC"). Telegram sends both of strangers and later stops, so what has come once is kept,
 * on this device only. Nothing is asked for: this only looks at the settings of a chat that arrive anyway. They are shown
 * behind a calendar in the profile's ID row.
 */
public final class TGHubRegistration {

    private static final int DAY = 24 * 60 * 60;

    /** What Telegram has said of one person, each with the time it said so last; null and 0: it never did. */
    static final class Known {
        final String month, country;
        final int monthDate, countryDate;

        Known(String month, int monthDate, String country, int countryDate) {
            this.month = month;
            this.monthDate = monthDate;
            this.country = country;
            this.countryDate = countryDate;
        }

        /** With what has come now. The same object if there is nothing to write down: the same again is noted once a day. */
        Known with(String month, String country, int now) {
            final boolean newMonth = month != null && (!month.equals(this.month) || now - monthDate >= DAY);
            final boolean newCountry = country != null && (!country.equals(this.country) || now - countryDate >= DAY);
            return !newMonth && !newCountry ? this : new Known(newMonth ? month : this.month, newMonth ? now : monthDate, newCountry ? country : this.country, newCountry ? now : countryDate);
        }
    }

    private static final Known NOTHING = new Known(null, 0, null, 0);

    @SuppressWarnings("unchecked")
    private static final Map<Long, Known>[] maps = new Map[UserConfig.MAX_ACCOUNT_COUNT];

    private TGHubRegistration() {
    }

    // --- what comes ---

    /** Hook in {@code MessagesController.savePeerSettings}, where all of them arrive. Interface thread. */
    public static void onPeerSettings(int account, long dialogId, TLRPC.PeerSettings settings) {
        final String month = month(settings.registration_month), country = country(settings.phone_country);
        if (dialogId <= 0 || month == null && country == null) {
            return; // what was known before stays
        }
        final long self = UserConfig.getInstance(account).getClientUserId();
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            try {
                if (UserConfig.getInstance(account).getClientUserId() != self || !TGHubReadDates.isPerson(account, dialogId)) {
                    return;
                }
                final Known before = known(account, dialogId), after = before.with(month, country, now);
                if (after != before) {
                    map(account).put(dialogId, after);
                    TGHubHistoryStore.getInstance(account).putRegistration(dialogId, after);
                    AndroidUtilities.runOnUIThread(() -> redraw(account, dialogId));
                }
            } catch (RuntimeException e) {
                FileLog.e(e);
            }
        });
        AndroidUtilities.runOnUIThread(() -> redraw(account, dialogId)); // when the settings are in place
    }

    /** "02.2022" as Telegram sends it, or null: anything else is not kept. */
    static String month(String value) {
        return value != null && value.matches("(0?[1-9]|1[0-2])\\.[0-9]{4}") ? value : null;
    }

    /** Two letters, "FT" for the anonymous numbers of Fragment; or null. */
    static String country(String value) {
        return value != null && value.matches("[A-Za-z]{2}") ? value.toUpperCase(java.util.Locale.ROOT) : null;
    }

    // --- records ---

    private static Map<Long, Known> map(int account) {
        Map<Long, Known> map = maps[account];
        if (map == null) {
            synchronized (TGHubRegistration.class) {
                map = maps[account];
                if (map == null) {
                    map = new ConcurrentHashMap<>();
                    if (UserConfig.getInstance(account).getClientUserId() != 0) {
                        map.putAll(TGHubHistoryStore.getInstance(account).loadRegistrations());
                    }
                    maps[account] = map;
                }
            }
        }
        return map;
    }

    static Known known(int account, long userId) {
        final Known known = map(account).get(userId);
        return known == null ? NOTHING : known;
    }

    static void preload(int account) {
        map(account);
    }

    /** What the database no longer has: read again when needed. */
    static void forget(int account) {
        synchronized (TGHubRegistration.class) {
            maps[account] = null;
        }
    }

    // --- clearing ---

    /** So many of Telegram's stored profiles are looked at in one go. */
    private static final int PAGE = 100;
    /** The bits of {@code registration_month} and {@code phone_country} in the flags of the settings. */
    private static final int SENT = 1 << 15 | 1 << 16;

    /**
     * The records of one person, or (0) of all, are gone from the database. Telegram's own settings of them, in memory and
     * stored with the full profile, still hold both and would show them again, though Telegram has not said it again: they
     * go there too. Nobody is asked. Storage queue.
     */
    static void clear(int account, long userId) {
        forget(account);
        AndroidUtilities.runOnUIThread(() -> clearInMemory(account, userId));
        clearStored(account, UserConfig.getInstance(account).getClientUserId(), userId, 0);
    }

    /** The same settings without both, or null if there is nothing to take out. A copy: they may just be being stored. */
    static TLRPC.PeerSettings without(TLRPC.PeerSettings settings) {
        if (settings == null || settings.registration_month == null && settings.phone_country == null) {
            return null;
        }
        final TLRPC.PeerSettings result = TLObject.deepCopy(settings, TLRPC.PeerSettings::TLdeserialize);
        if (result != null) {
            result.registration_month = null;
            result.phone_country = null;
            result.flags &= ~SENT;
        }
        return result;
    }

    private static void clearInMemory(int account, long userId) {
        final MessagesController controller = MessagesController.getInstance(account);
        for (int i = 0; i < controller.fullUsers.size(); i++) {
            final TLRPC.UserFull info = controller.fullUsers.valueAt(i);
            final TLRPC.PeerSettings settings = info == null || userId != 0 && controller.fullUsers.keyAt(i) != userId ? null : without(info.settings);
            if (settings != null) {
                info.settings = settings;
            }
        }
        for (int i = 0; i < controller.userPeerSettings.size(); i++) {
            final TLRPC.PeerSettings settings = userId != 0 && controller.userPeerSettings.keyAt(i) != userId ? null : without(controller.userPeerSettings.valueAt(i));
            if (settings != null) {
                controller.userPeerSettings.setValueAt(i, settings);
            }
        }
        final Row last = row;
        final TextDetailCell cell = last == null ? null : last.cell.get();
        final BaseFragment fragment = last == null ? null : last.fragment.get();
        if (cell != null && fragment != null && fragment.getCurrentAccount() == account && text(account, last.userId) == null) {
            cell.setImage(null);
        }
    }

    /** Those behind {@code after}, page by page, so that the queue is free in between. */
    private static void clearStored(int account, long self, long userId, long after) {
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        final SQLiteDatabase database = storage.getDatabase();
        if (self == 0 || database == null || UserConfig.getInstance(account).getClientUserId() != self) {
            return;
        }
        int count = 0;
        long last = after;
        try {
            final ArrayList<TLRPC.UserFull> changed = new ArrayList<>();
            final ArrayList<Long> ids = new ArrayList<>();
            final SQLiteCursor cursor = database.queryFinalized("SELECT uid, info FROM user_settings WHERE " + (userId != 0 ? "uid = " + userId : "uid > " + after + " ORDER BY uid LIMIT " + PAGE));
            try {
                while (cursor.next()) {
                    count++;
                    last = cursor.longValue(0);
                    final NativeByteBuffer data = cursor.byteBufferValue(1);
                    if (data == null) {
                        continue;
                    }
                    TLRPC.UserFull info = null;
                    try {
                        info = TLRPC.UserFull.TLdeserialize(data, data.readInt32(false), false);
                    } catch (RuntimeException e) {
                        FileLog.e(e); // Telegram cannot read it either; the others go on
                    }
                    data.reuse();
                    final TLRPC.PeerSettings settings = info == null ? null : without(info.settings);
                    if (settings != null) {
                        info.settings = settings;
                        changed.add(info);
                        ids.add(last);
                    }
                }
            } finally {
                cursor.dispose();
            }
            for (int i = 0; i < changed.size(); i++) {
                final NativeByteBuffer data = new NativeByteBuffer(changed.get(i).getObjectSize());
                final SQLitePreparedStatement state = database.executeFast("UPDATE user_settings SET info = ? WHERE uid = ?");
                try {
                    changed.get(i).serializeToStream(data);
                    state.bindByteBuffer(1, data);
                    state.bindLong(2, ids.get(i));
                    state.step();
                } finally {
                    state.dispose();
                    data.reuse();
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (userId == 0 && count == PAGE && last > after) {
            final long next = last;
            storage.getStorageQueue().postRunnable(() -> clearStored(account, self, userId, next));
        } else {
            AndroidUtilities.runOnUIThread(() -> clearInMemory(account, userId)); // what was being read meanwhile
        }
    }

    // --- showing ---

    /** What the calendar says, or null if Telegram has never told the month: {when, the country or null}. */
    static String[] text(int account, long userId) {
        if (userId <= 0 || !TGHubPeerId.inProfile()) {
            return null;
        }
        final TLRPC.PeerSettings settings = MessagesController.getInstance(account).getPeerSettings(userId);
        final String monthNow = settings == null ? null : month(settings.registration_month), countryNow = settings == null ? null : country(settings.phone_country);
        final Known known = known(account, userId);
        final String month = monthNow != null ? monthNow : known.month, country = countryNow != null ? countryNow : known.country;
        if (month == null) {
            return null;
        }
        final TLRPC.User user = MessagesController.getInstance(account).getUser(userId);
        final int dot = month.indexOf('.');
        return new String[]{
            TGHubStrings.accountCreated(user == null ? "" : UserObject.getFirstName(user), Integer.parseInt(month.substring(0, dot)), Integer.parseInt(month.substring(dot + 1))),
            country == null ? null : TGHubStrings.phoneCountry("FT".equals(country) ? null : name(country), countryNow != null ? 0 : known.countryDate)
        };
    }

    private static String name(String country) {
        final String name = LocaleController.getCountryName(country);
        return TextUtils.isEmpty(name) ? country : name;
    }

    /** The ID row that is on the screen, to show the calendar as soon as Telegram's answer is there. */
    private static final class Row {
        final WeakReference<TextDetailCell> cell;
        final WeakReference<BaseFragment> fragment;
        final long userId;
        final int color;

        Row(TextDetailCell cell, BaseFragment fragment, long userId, int color) {
            this.cell = new WeakReference<>(cell);
            this.fragment = new WeakReference<>(fragment);
            this.userId = userId;
            this.color = color;
        }
    }

    private static Row row;

    /** Hook in the profile, for each row of this kind that is filled: {@code userId} 0 if it is not a person's ID row. */
    public static void bind(BaseFragment fragment, TextDetailCell cell, long userId, int color) {
        if (userId == 0) {
            if (row != null && row.cell.get() == cell) {
                row = null; // the view is used for something else now
            }
            return;
        }
        row = new Row(cell, fragment, userId, color);
        final int account = fragment.getCurrentAccount();
        if (text(account, userId) == null) {
            return; // no image, as the profile has just set it
        }
        final Drawable calendar = cell.getContext().getResources().getDrawable(R.drawable.msg_calendar2).mutate();
        calendar.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.MULTIPLY));
        cell.setImage(calendar, TGHubStrings.accountCreatedTitle());
        cell.setImageClickListener(v -> {
            final String[] now = text(account, userId);
            if (now != null && now[1] != null) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.chats_infotip, now[0], now[1]).show();
            } else if (now != null) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.chats_infotip, now[0], 2).show();
            }
        });
    }

    private static void redraw(int account, long userId) {
        final Row last = row;
        final TextDetailCell cell = last == null ? null : last.cell.get();
        final BaseFragment fragment = last == null ? null : last.fragment.get();
        if (cell != null && fragment != null && last.userId == userId && fragment.getCurrentAccount() == account && !cell.hasImage()) {
            bind(fragment, cell, userId, last.color);
        }
    }
}
