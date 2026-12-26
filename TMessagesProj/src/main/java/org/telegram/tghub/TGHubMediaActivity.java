package org.telegram.tghub;

import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * "Сохранять медиа" (spec docs/spec/media-download.md): in which chats media is saved; and, one screen further, which
 * media is saved in chats of one type, and which is downloaded at once.
 */
public class TGHubMediaActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ALL = -1;

    private static final int ID_MEDIA = 1;
    private static final int ID_WIFI_ONLY = 2;
    private static final int ID_ROAMING = 3;
    private static final int ID_LIMIT = 4;
    private static final int ID_TYPE = 100; // + media type
    private static final int ID_SAVE = 200; // + bit
    private static final int ID_AHEAD = 300; // + bit

    /** The type of chats, or {@link #ALL}. */
    private final int type;

    public TGHubMediaActivity() {
        this(ALL);
    }

    private TGHubMediaActivity(int type) {
        this.type = type;
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.didUpdateConnectionState);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.didUpdateConnectionState);
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        update();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        update(); // another network: the line about Telegram's auto-download
    }

    private void update() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected CharSequence getTitle() {
        return type == ALL ? TGHubStrings.saveMedia() : title(type);
    }

    private static String title(int mediaType) {
        switch (mediaType) {
            case TGHubHistorySettings.MEDIA_PRIVATE_GROUP:
                return TGHubStrings.chatsPrivateGroups();
            case TGHubHistorySettings.MEDIA_PUBLIC_GROUP:
                return TGHubStrings.chatsPublicGroups();
            case TGHubHistorySettings.MEDIA_PRIVATE_CHANNEL:
                return TGHubStrings.chatsPrivateChannels();
            case TGHubHistorySettings.MEDIA_PUBLIC_CHANNEL:
                return TGHubStrings.chatsPublicChannels();
            case TGHubHistorySettings.MEDIA_PRIVATE:
            default:
                return TGHubStrings.chatsPrivate();
        }
    }

    private static String summary(int account, int mediaType) {
        final StringBuilder kinds = new StringBuilder();
        boolean saves = false;
        for (int bit : TGHubHistorySettings.MEDIA_BITS) {
            saves |= TGHubHistorySettings.savesKind(account, mediaType, bit);
            if (TGHubHistorySettings.loadsAhead(account, mediaType, bit)) {
                final String kind = kind(bit);
                kinds.append(kinds.length() == 0 ? "" : ", ").append(bit == TGHubHistorySettings.BIT_GIF ? kind : kind.toLowerCase());
            }
        }
        if (!saves || !TGHubHistorySettings.saveMedia(account) || !TGHubHistorySettings.saveMedia(account, mediaType)) {
            return TGHubStrings.mediaNotSaved();
        }
        return TGHubStrings.mediaAheadSummary(kinds.toString());
    }

    private static String kind(int bit) {
        switch (bit) {
            case TGHubHistorySettings.BIT_PHOTO:
                return TGHubStrings.kind(TGHubHistoryStore.KIND_PHOTO);
            case TGHubHistorySettings.BIT_VIDEO:
                return TGHubStrings.kind(TGHubHistoryStore.KIND_VIDEO);
            case TGHubHistorySettings.BIT_VOICE:
                return TGHubStrings.kind(TGHubHistoryStore.KIND_VOICE);
            case TGHubHistorySettings.BIT_GIF:
                return TGHubStrings.kind(TGHubHistoryStore.KIND_GIF);
            case TGHubHistorySettings.BIT_MUSIC:
                return TGHubStrings.kind(TGHubHistoryStore.KIND_MUSIC);
            case TGHubHistorySettings.BIT_FILE:
            default:
                return TGHubStrings.kind(TGHubHistoryStore.KIND_FILE);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final int account = currentAccount;
        final String off = TGHubMediaAhead.isAutoDownloadOff(account) ? TGHubStrings.mediaAheadOff() : null;
        if (type == ALL) {
            items.add(UItem.asCheck(ID_MEDIA, TGHubStrings.saveMedia()).setChecked(TGHubHistorySettings.saveMedia(account)));
            items.add(UItem.asShadow(null));
            for (int type = TGHubHistorySettings.MEDIA_PRIVATE; type <= TGHubHistorySettings.MEDIA_PUBLIC_CHANNEL; type++) {
                items.add(UItem.asButtonCheck(ID_TYPE + type, title(type), summary(account, type)).setChecked(TGHubHistorySettings.saveMedia(account, type)));
            }
            items.add(UItem.asShadow(-1, null));
            final boolean wifiOnly = TGHubHistorySettings.mediaAheadWifiOnly(account);
            items.add(UItem.asCheck(ID_WIFI_ONLY, TGHubStrings.mediaAheadWifiOnly()).setChecked(wifiOnly));
            items.add(UItem.asCheck(ID_ROAMING, TGHubStrings.mediaAheadRoaming()).setChecked(!wifiOnly && TGHubHistorySettings.mediaAheadRoaming(account)).setEnabled(!wifiOnly));
            items.add(UItem.asShadow(off));
            return;
        }
        items.add(UItem.asHeader(TGHubStrings.mediaSave()));
        for (int bit : TGHubHistorySettings.MEDIA_BITS) {
            items.add(UItem.asCheck(ID_SAVE + bit, kind(bit)).setChecked(TGHubHistorySettings.savesKind(account, type, bit)));
        }
        items.add(UItem.asShadow(TGHubStrings.mediaSaveFooter()));
        items.add(UItem.asHeader(TGHubStrings.mediaAhead()));
        for (int bit : TGHubHistorySettings.MEDIA_BITS) {
            items.add(UItem.asCheck(ID_AHEAD + bit, kind(bit)).setChecked(TGHubHistorySettings.loadsAhead(account, type, bit)).setEnabled(TGHubHistorySettings.savesKind(account, type, bit)));
        }
        items.add(UItem.asShadow(TGHubStrings.mediaAheadFooter() + (off == null ? "" : "\n\n" + off)));
        items.add(UItem.asButton(ID_LIMIT, TGHubStrings.mediaAheadLimit(), TGHubStrings.mediaLimit(TGHubHistorySettings.mediaAheadLimit(account, type))));
        items.add(UItem.asShadow(TGHubStrings.mediaAheadLimitFooter()));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int account = currentAccount, id = item.id;
        if (id == ID_MEDIA) {
            TGHubHistorySettings.setSaveMedia(account, !TGHubHistorySettings.saveMedia(account));
        } else if (id == ID_WIFI_ONLY) {
            TGHubHistorySettings.setMediaAheadWifiOnly(account, !TGHubHistorySettings.mediaAheadWifiOnly(account));
        } else if (id == ID_ROAMING) {
            TGHubHistorySettings.setMediaAheadRoaming(account, !TGHubHistorySettings.mediaAheadRoaming(account));
        } else if (id == ID_LIMIT) {
            showLimits();
            return;
        } else if (id >= ID_TYPE && id <= ID_TYPE + TGHubHistorySettings.MEDIA_PUBLIC_CHANNEL) {
            final int type = id - ID_TYPE, side = AndroidUtilities.dp(76); // the switch, right of the row's line
            if (LocaleController.isRTL ? x > side : x < view.getMeasuredWidth() - side) {
                presentFragment(new TGHubMediaActivity(type));
                return;
            }
            TGHubHistorySettings.setSaveMedia(account, type, !TGHubHistorySettings.saveMedia(account, type));
        } else if (id > ID_SAVE && id <= ID_SAVE + TGHubHistorySettings.BIT_FILE) {
            final int bit = id - ID_SAVE;
            TGHubHistorySettings.setSavesKind(account, type, bit, !TGHubHistorySettings.savesKind(account, type, bit));
        } else if (id > ID_AHEAD && id <= ID_AHEAD + TGHubHistorySettings.BIT_FILE) {
            final int bit = id - ID_AHEAD;
            if (!TGHubHistorySettings.savesKind(account, type, bit)) {
                return;
            }
            TGHubHistorySettings.setLoadsAhead(account, type, bit, !TGHubHistorySettings.loadsAhead(account, type, bit));
        } else {
            return;
        }
        update();
        TGHubMediaAhead.onSettings(account);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void showLimits() {
        if (getParentActivity() == null) {
            return;
        }
        final int[] limits = TGHubHistorySettings.MEDIA_LIMITS;
        final CharSequence[] titles = new CharSequence[limits.length];
        for (int i = 0; i < limits.length; i++) {
            titles[i] = TGHubStrings.mediaLimit(limits[i]);
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.mediaAheadLimit());
        builder.setItems(titles, (dialog, which) -> {
            TGHubHistorySettings.setMediaAheadLimit(currentAccount, type, limits[which]);
            update();
        });
        showDialog(builder.create());
    }
}
