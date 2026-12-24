package org.telegram.tghub;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The accounts in the user's own order (docs/spec/interface.md, "Порядок аккаунтов"): dragged in the list of Settings,
 * the same wherever accounts are listed. One list of user ids for the application, apart from Telegram's records of the
 * accounts, which stay as they are. Without it the order is Telegram's.
 */
public final class TGHubAccountOrder {

    private static final String PREFERENCES = "tghub_accounts";
    private static final String KEY_ORDER = "order";

    private static volatile List<Long> loaded;

    private TGHubAccountOrder() {
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static synchronized List<Long> order() {
        if (loaded == null) {
            loaded = AccountOrder.read(preferences().getString(KEY_ORDER, null));
        }
        return loaded;
    }

    private static synchronized void save(List<Long> order) {
        loaded = order;
        if (order.isEmpty()) {
            preferences().edit().remove(KEY_ORDER).apply();
        } else {
            preferences().edit().putString(KEY_ORDER, AccountOrder.write(order)).apply();
        }
    }

    private static long id(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    /** Hook in every list of accounts, in place of the sorting by the time of login. */
    public static void sort(List<Integer> accounts) {
        final List<Long> order = order();
        Collections.sort(accounts, (a, b) -> AccountOrder.compare(order, id(a), UserConfig.getInstance(a).loginTime, id(b), UserConfig.getInstance(b).loginTime));
    }

    /** The user has dragged an account: {@code shown} as they stand now. The current one is not among them and keeps its place. */
    public static void onDragged(List<Integer> shown) {
        final ArrayList<Integer> all = new ArrayList<>();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (UserConfig.getInstance(account).isClientActivated()) {
                all.add(account);
            }
        }
        sort(all);
        save(AccountOrder.dragged(ids(all), ids(shown)));
    }

    private static List<Long> ids(List<Integer> accounts) {
        final List<Long> ids = new ArrayList<>();
        for (Integer account : accounts) {
            ids.add(id(account));
        }
        return ids;
    }

    /** The account logs out: if it comes back, it is a new one. */
    static void forget(long userId) {
        final List<Long> order = new ArrayList<>(order());
        if (order.remove(Long.valueOf(userId))) {
            save(order);
        }
    }
}
