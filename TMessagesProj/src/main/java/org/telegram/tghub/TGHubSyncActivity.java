package org.telegram.tghub;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tghub.sync.Link;
import org.telegram.tghub.sync.Output;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

/** Settings ▸ TGHub ▸ Sync (spec docs/spec/sync-clients.md, "Экраны"). Per account. */
public class TGHubSyncActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_PASTE = 1, ID_STATUS = 2, ID_AGAIN = 3, ID_CONNECT = 4, ID_DEVICES = 5, ID_UPLOAD = 6, ID_WIFI = 7, ID_LOAD = 8,
        ID_USED = 9, ID_SERVER = 10, ID_LEAVE = 11, ID_CODE = 12, ID_CANCEL = 13,
        ID_ANEW = 14, ID_BY_CODE = 15, ID_FORGET = 16, ID_TAKE_BACK = 17, ID_DELETE_GONE = 18, ID_TERMS_KEEP = 19, ID_TERMS_LONGER = 20,
        ID_AGE_KEEP = 21, ID_AGE_CHANGE = 22, ID_SHOW_GONE = 23, ID_LAST = 24, ID_WAITING = 25, ID_DIAGNOSTICS = 26;

    /** What Sync's state or server is, over what it is called: beside each other they do not fit. Nothing to press. */
    public static class Fact extends UItem.UItemFactory<TextDetailCell> {
        static { setup(new Fact()); }

        @Override
        public TextDetailCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new TextDetailCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((TextDetailCell) view).setTextAndValue(item.text, item.textValue, divider);
        }

        static UItem of(int id, String name, String value) {
            final UItem item = UItem.ofFactory(Fact.class);
            item.id = id;
            item.text = value;
            item.textValue = name;
            return item;
        }

        @Override
        public boolean isClickable() {
            return false;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return TextUtils.equals(a.text, b.text) && TextUtils.equals(a.textValue, b.textValue);
        }
    }

    private TGHubSyncDiagnostics.Facts facts;
    private final TGHubSyncLook look = new TGHubSyncLook(this::load);

    /** What the user has seen of the news. */
    private final ArrayList<Output.Event> shown = new ArrayList<>();

    /** The link this device is being connected with, while the application runs: a wrong code is not the end. */
    static final Link[] joining = new Link[UserConfig.MAX_ACCOUNT_COUNT];

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.sync();
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.tghubSyncChanged);
        TGHubSync.getInstance(currentAccount).askUsage();
        load();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.tghubSyncChanged);
        look.stop();
        TGHubSync.getInstance(currentAccount).seen(shown);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        look.changed();
    }

    private void load() {
        TGHubSync.getInstance(currentAccount).facts(now -> {
            facts = now;
            update();
        });
    }

    private void update() {
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        TGHubSync.getInstance(currentAccount).tryNow();
        update();
    }

    static String statusText(int status) {
        switch (status) {
            case TGHubSync.CONNECTING:
                return TGHubStrings.syncStatusConnecting();
            case TGHubSync.SYNCED:
                return TGHubStrings.syncStatusSynced();
            case TGHubSync.STOPPED:
                return TGHubStrings.syncStatusStopped();
            case TGHubSync.LEAVING:
                return TGHubStrings.syncLeaving();
            case TGHubSync.UNREACHABLE:
            case TGHubSync.PROXY:
                return TGHubStrings.syncStatusUnreachable();
            default:
                return TGHubStrings.syncStatusSyncing();
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final TGHubSync sync = TGHubSync.getInstance(currentAccount);
        final int status = sync.status();
        if (status == TGHubSync.OFF) {
            items.add(UItem.asShadow(TGHubStrings.syncAbout()));
            if (sync.ended() >= 0) {
                items.add(UItem.asShadow(TGHubStrings.syncStopped(sync.ended(), "")));
            }
            items.add(UItem.asButton(ID_PASTE, R.drawable.msg_link2, TGHubStrings.syncPasteLink()).accent());
            items.add(UItem.asShadow(TGHubStrings.syncPasteLinkInfo()));
            fillGone(items, sync);
            fillAge(items, sync);
            return;
        }
        items.add(Fact.of(ID_STATUS, TGHubStrings.syncStatus(), statusText(status)));
        if (sync.isMember() && facts != null) {
            items.add(Fact.of(ID_LAST, TGHubStrings.syncLast(), facts.syncedAt == 0 ? TGHubStrings.syncNever() : TGHubStrings.syncWhen(TGHubTimes.day(facts.syncedAt), TGHubTimes.time(facts.syncedAt))));
            final long records = status == TGHubSync.SYNCED ? 0 : facts.records; // they may be a second old
            if (records > 0 || facts.upload > 0) {
                items.add(Fact.of(ID_WAITING, TGHubStrings.diagnosticsUpload(), TGHubStrings.syncRecordsAndFiles(records, Math.max(0, facts.upload))));
            }
        }
        if (sync.isRemoved()) {
            items.add(UItem.asShadow(sync.stopText()));
            items.add(UItem.asButton(ID_ANEW, R.drawable.msg_retry, TGHubStrings.syncCreateAnew()).accent());
            items.add(UItem.asButton(ID_BY_CODE, R.drawable.msg_permissions, TGHubStrings.syncConnectByCode()).accent());
            items.add(UItem.asButton(ID_PASTE, R.drawable.msg_link2, TGHubStrings.syncPasteLink()).accent());
            items.add(UItem.asShadow(TGHubStrings.syncPasteLinkInfo()));
            items.add(Fact.of(ID_SERVER, TGHubStrings.syncServer(), sync.host()));
            items.add(UItem.asButton(ID_FORGET, TGHubStrings.syncDisconnectThis()).red());
            fillGone(items, sync);
            fillAge(items, sync);
            return;
        }
        if (status == TGHubSync.STOPPED) {
            items.add(UItem.asButton(ID_AGAIN, TGHubStrings.syncTryAgain()));
            items.add(UItem.asShadow(sync.stopText()));
        } else if (status == TGHubSync.PROXY) {
            items.add(UItem.asShadow(TGHubStrings.syncProxy()));
        } else if (status == TGHubSync.LEAVING) {
            items.add(UItem.asShadow(TGHubStrings.syncLeavingInfo()));
            items.add(Fact.of(ID_SERVER, TGHubStrings.syncServer(), sync.host()));
            return;
        }
        shown.clear();
        for (Output.Event warning : sync.warnings()) {
            items.add(UItem.asShadow(sync.warningText(warning)));
            shown.add(warning);
        }
        if (!sync.isMember()) {
            if (joining[currentAccount] != null) {
                items.add(UItem.asShadow(sync.pairingFailure() >= 0 ? TGHubStrings.syncPairingFailed(sync.pairingFailure()) : TGHubStrings.syncWaitApproval()));
                if (sync.pairingFailure() >= 0) {
                    items.add(UItem.asButton(ID_CODE, R.drawable.msg_permissions, TGHubStrings.syncEnterCode()).accent());
                }
            }
            items.add(Fact.of(ID_SERVER, TGHubStrings.syncServer(), sync.host()));
            items.add(UItem.asButton(ID_CANCEL, LocaleController.getString(R.string.Cancel)).red());
            return;
        }
        joining[currentAccount] = null;
        if (sync.needsInvitation()) {
            items.add(UItem.asButton(ID_PASTE, R.drawable.msg_link2, TGHubStrings.syncPasteLink()).accent());
        }
        fillGone(items, sync);
        fillAge(items, sync);
        final long[] terms = sync.terms();
        if (terms != null) {
            items.add(UItem.asShadow(TGHubStrings.syncCheckTerms(terms[0], terms[1])));
            items.add(UItem.asButton(ID_TERMS_KEEP, R.drawable.msg_text_check, TGHubStrings.syncTermsRight()).accent());
            if (terms[0] != 0 || terms[1] != 0) {
                items.add(UItem.asButton(ID_TERMS_LONGER, TGHubStrings.syncTermsForever()));
            }
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(ID_CONNECT, R.drawable.msg_addbot, TGHubStrings.syncConnectDevice()).accent());
        int devices = 0;
        for (Output.Device device : sync.devices()) {
            devices += device.connected ? 1 : 0;
        }
        items.add(UItem.asButton(ID_DEVICES, R.drawable.msg2_devices, TGHubStrings.syncDevices(), devices == 0 ? "" : String.valueOf(devices)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asSwitchNoIcon(ID_UPLOAD, TGHubStrings.syncUploadMedia()).setChecked(sync.uploadsMedia()));
        items.add(UItem.asSwitchNoIcon(ID_LOAD, TGHubStrings.syncLoadByItself()).setChecked(sync.loadsByItself()));
        items.add(UItem.asSwitchNoIcon(ID_WIFI, TGHubStrings.syncWifiOnly()).setChecked(sync.wifiOnly()));
        items.add(UItem.asShadow(null));

        final Output.Usage usage = sync.usage();
        if (usage != null) {
            items.add(UItem.asButton(ID_USED, TGHubStrings.syncUsed(), usage.userLimit == null ? AndroidUtilities.formatFileSize(usage.blobs + usage.text)
                : TGHubStrings.syncUsedOf(AndroidUtilities.formatFileSize(usage.user), AndroidUtilities.formatFileSize(usage.userLimit))));
        }
        items.add(Fact.of(ID_SERVER, TGHubStrings.syncServer(), sync.host()));
        items.add(UItem.asButton(ID_DIAGNOSTICS, TGHubStrings.diagnostics()));
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(ID_LEAVE, TGHubStrings.syncDisconnectThis()).red());
        items.add(UItem.asShadow(TGHubStrings.syncDisconnectThisInfo()));
    }

    /** What a device that is not trusted had written: it waits for the user, whatever becomes of Sync. */
    private static void fillGone(ArrayList<UItem> items, TGHubSync sync) {
        if (sync.gone() > 0) {
            items.add(UItem.asShadow(goneText(sync)));
            items.add(UItem.asButton(ID_SHOW_GONE, R.drawable.msg_view_file, TGHubStrings.syncShowHidden()).accent());
            items.add(UItem.asButton(ID_TAKE_BACK, R.drawable.msg_retry, TGHubStrings.syncTakeBack()).accent());
            items.add(UItem.asButton(ID_DELETE_GONE, R.drawable.msg_delete, TGHubStrings.syncDeleteGone()).red());
        }
    }

    /** For how long this device keeps what it has saved: another one may have set that. */
    private void fillAge(ArrayList<UItem> items, TGHubSync sync) {
        if (sync.agePaused()) {
            items.add(UItem.asShadow(TGHubStrings.syncAgePaused() + "\n\n" + TGHubHistoryActivity.retentionList(currentAccount)));
            items.add(UItem.asButton(ID_AGE_KEEP, R.drawable.msg_text_check, TGHubStrings.syncAgeKeep()).accent());
            items.add(UItem.asButton(ID_AGE_CHANGE, R.drawable.msg_edit, TGHubStrings.syncAgeChange()).accent());
        }
    }

    private void askLeave(TGHubSync sync) {
        final int erased = sync.erased();
        if (erased == 0) {
            confirm(TGHubStrings.syncDisconnectThis(), TGHubStrings.syncDisconnectThisInfo(), TGHubStrings.syncDisconnect(), () -> leave(sync, false));
        } else if (getParentActivity() != null) {
            final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
            builder.setTitle(TGHubStrings.syncDisconnectThis());
            builder.setMessage(TGHubStrings.syncErasedWillGo(erased) + "\n\n" + TGHubStrings.syncDisconnectThisInfo());
            builder.setItems(new CharSequence[]{TGHubStrings.syncDisconnect(), TGHubStrings.syncRestoreAndDisconnect()}, (dialog, which) -> leave(sync, which == 0));
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
            showDialog(builder.create());
        }
    }

    private void leave(TGHubSync sync, boolean delete) {
        sync.leave(delete);
        TGHubSyncUi.notice(this, TGHubStrings.syncLeaving());
    }

    private static String goneText(TGHubSync sync) {
        return TGHubStrings.syncGone(sync.gone(), sync.goneBy());
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final TGHubSync sync = TGHubSync.getInstance(currentAccount);
        switch (item.id) {
            case ID_PASTE:
                paste();
                break;
            case ID_AGAIN:
                confirm(TGHubStrings.syncTryAgain(), TGHubStrings.syncTryAgainConfirm(), TGHubStrings.syncTryAgain(), sync::tryAgain);
                break;
            case ID_SHOW_GONE:
                presentFragment(new TGHubSyncHiddenActivity());
                break;
            case ID_TAKE_BACK:
                sync.takeBack(); // shows and passes on, deletes nothing
                break;
            case ID_DELETE_GONE:
                confirm(TGHubStrings.syncDeleteGone(), goneText(sync) + ".\n\n" + TGHubStrings.syncDeleteGoneInfo(), TGHubStrings.syncDeleteGone(), sync::deleteGone);
                break;
            case ID_TERMS_KEEP:
                sync.termsSeen(false);
                break;
            case ID_TERMS_LONGER:
                sync.termsSeen(true);
                break;
            case ID_CONNECT:
                presentFragment(new TGHubSyncCodeActivity());
                break;
            case ID_DIAGNOSTICS:
                presentFragment(new TGHubSyncDiagnosticsActivity());
                break;
            case ID_DEVICES:
                presentFragment(new TGHubSyncDevicesActivity());
                break;
            case ID_UPLOAD:
                sync.setUploadsMedia(!sync.uploadsMedia());
                update();
                break;
            case ID_LOAD:
                sync.setLoadsByItself(!sync.loadsByItself());
                update();
                break;
            case ID_WIFI:
                sync.setWifiOnly(!sync.wifiOnly());
                update();
                break;
            case ID_LEAVE:
                askLeave(sync);
                break;
            case ID_AGE_KEEP:
                sync.ageSeen();
                break;
            case ID_AGE_CHANGE:
                presentFragment(new TGHubHistoryActivity());
                break;
            case ID_ANEW:
                final Link former = sync.formerLink();
                if (former != null) {
                    sync.create(former, text -> TGHubSyncUi.alert(currentAccount, text));
                }
                break;
            case ID_BY_CODE:
                final Link same = sync.formerLink();
                if (same != null) {
                    TGHubSyncUi.askCode(this, currentAccount, same);
                }
                break;
            case ID_FORGET:
                confirm(TGHubStrings.syncDisconnectThis(), TGHubStrings.syncStopped(Output.Event.STOP_REMOVED, ""), TGHubStrings.syncDisconnect(), sync::forgetRemoved);
                break;
            case ID_CODE:
                if (joining[currentAccount] != null) {
                    TGHubSyncUi.askCode(this, currentAccount, joining[currentAccount]);
                }
                break;
            case ID_CANCEL:
                joining[currentAccount] = null;
                sync.leave(false);
                break;
        }
    }

    private void confirm(String title, String message, String button, Runnable action) {
        if (getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(title);
        builder.setMessage(message);
        builder.setPositiveButton(button, (dialog, which) -> action.run());
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
    }

    private void paste() {
        final ClipboardManager clipboard = (ClipboardManager) ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE);
        final ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        final CharSequence text = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).coerceToText(ApplicationLoader.applicationContext);
        if (text == null || !Link.looksLike(text.toString())) {
            TGHubSyncUi.notice(this, TGHubStrings.syncNoLink());
            return;
        }
        TGHubSyncUi.openLink(currentAccount, text.toString().trim());
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
