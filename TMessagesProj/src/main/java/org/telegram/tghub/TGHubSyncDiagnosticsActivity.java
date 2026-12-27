package org.telegram.tghub;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings ▸ TGHub ▸ Sync ▸ "Диагностика" (spec docs/spec/sync-clients.md, "Состояние и диагностика"): what this device
 * knows of its own Sync. Looking at it asks the server for nothing.
 */
public class TGHubSyncDiagnosticsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_MEDIA = 1, ID_TEXTS = 2, ID_UPLOAD = 3, ID_DOWNLOAD = 4, ID_ERROR = 5, ID_CORE = 6, ID_APP = 7, ID_COPY = 8;

    /** The error in words, and when: on a narrow screen that takes more than one line. */
    public static final class LongFact extends TGHubSyncActivity.Fact {
        static { setup(new LongFact()); }

        @Override
        public TextDetailCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new TextDetailCell(context, resourcesProvider, true, false);
        }

        static UItem of(int id, String name, String value) {
            final UItem item = UItem.ofFactory(LongFact.class);
            item.id = id;
            item.text = value;
            item.textValue = name;
            return item;
        }
    }

    private TGHubSyncDiagnostics.Facts facts;
    private final TGHubSyncLook look = new TGHubSyncLook(this::load);

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.diagnostics();
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.tghubSyncChanged);
        load();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.tghubSyncChanged);
        look.stop();
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        look.changed();
    }

    private void load() {
        TGHubSync.getInstance(currentAccount).facts(now -> {
            facts = now;
            if (listView != null) {
                listView.adapter.update(true);
            }
        });
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (facts == null) {
            return;
        }
        if (facts.media >= 0) {
            items.add(TGHubSyncActivity.Fact.of(ID_MEDIA, TGHubStrings.diagnosticsMedia(), AndroidUtilities.formatFileSize(facts.media)));
            items.add(TGHubSyncActivity.Fact.of(ID_TEXTS, TGHubStrings.diagnosticsTexts(), AndroidUtilities.formatFileSize(facts.text)));
        }
        items.add(TGHubSyncActivity.Fact.of(ID_UPLOAD, TGHubStrings.diagnosticsUpload(), TGHubStrings.syncRecordsAndFiles(facts.records, Math.max(0, facts.upload))));
        items.add(TGHubSyncActivity.Fact.of(ID_DOWNLOAD, TGHubStrings.diagnosticsDownload(), TGHubStrings.syncFiles(Math.max(0, facts.download))));
        items.add(LongFact.of(ID_ERROR, TGHubStrings.diagnosticsError(), facts.error == null ? TGHubStrings.syncNoError()
            : TGHubStrings.syncError(facts.error.kind) + ", " + TGHubStrings.syncWhen(TGHubTimes.day(facts.error.time), TGHubTimes.time(facts.error.time))));
        items.add(TGHubSyncActivity.Fact.of(ID_CORE, TGHubStrings.diagnosticsCore(), facts.core));
        items.add(TGHubSyncActivity.Fact.of(ID_APP, TGHubStrings.diagnosticsApp(), facts.app));
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(ID_COPY, R.drawable.msg_copy, TGHubStrings.diagnosticsCopy()).accent());
        items.add(UItem.asShadow(TGHubStrings.diagnosticsCopyInfo()));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_COPY && facts != null) {
            AndroidUtilities.addToClipboard(TGHubSyncDiagnostics.text(facts));
            BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
