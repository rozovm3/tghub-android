package org.telegram.tghub;

import android.view.View;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CacheChart;
import org.telegram.ui.Components.ViewPagerFixed;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * "Использование памяти" of the message history (spec, "Использование памяти"): the total size of what TGHub saved
 * and its diagram by kind (Telegram's own storage chart), the kinds with their sizes and a clear of the selected
 * ones; below them the chats by size, in the tabs "Личные", "Группы", "Каналы". A chat opens the same screen for that
 * chat only. Only TGHub's own data: Telegram's cache is not touched.
 */
public class TGHubHistoryStorageActivity extends UniversalFragment {

    private static final int ID_KIND = 100; // + kind
    private static final int ID_CLEAR = 2;
    private static final int ID_TAB = 200; // + chat type
    private static final int ID_CHAT = 1000; // + index in chats

    private static final int[] KIND_ORDER = {
        TGHubHistoryStore.KIND_PHOTO, TGHubHistoryStore.KIND_VIDEO, TGHubHistoryStore.KIND_FILE, TGHubHistoryStore.KIND_VOICE,
        TGHubHistoryStore.KIND_MUSIC, TGHubHistoryStore.KIND_GIF, TGHubHistoryStore.KIND_TEXT
    };
    /** The diagram's colours and particles, in {@link #KIND_ORDER}, as Telegram's storage screen colours its kinds. */
    private static final int[] KIND_COLORS = {
        Theme.key_statisticChartLine_lightblue, Theme.key_statisticChartLine_blue, Theme.key_statisticChartLine_green,
        Theme.key_statisticChartLine_lightgreen, Theme.key_statisticChartLine_purple, Theme.key_statisticChartLine_cyan,
        Theme.key_statisticChartLine_golden
    };
    private static final int[] KIND_PARTICLES = {
        R.raw.cache_photos, R.raw.cache_videos, R.raw.cache_documents, R.raw.cache_music, R.raw.cache_music,
        R.raw.cache_videos, R.raw.cache_other
    };

    private CacheChart chart;
    private ViewPagerFixed.TabsView tabsView;

    private final long dialogId;
    private final boolean[] selected = new boolean[TGHubHistoryStore.KIND_COUNT];
    private long[] sizes;
    private ArrayList<long[]> chats;
    private int tab = TGHubHistorySettings.CHAT_PRIVATE;

    /** dialogId 0: all chats. */
    public TGHubHistoryStorageActivity(long dialogId) {
        this.dialogId = dialogId;
        for (int kind = 0; kind < TGHubHistoryStore.KIND_COUNT; kind++) {
            selected[kind] = true;
        }
    }

    @Override
    public boolean onFragmentCreate() {
        load();
        return super.onFragmentCreate();
    }

    private void load() {
        final int account = currentAccount;
        final int chatType = tab;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final TGHubHistoryStore store = TGHubHistoryStore.getInstance(account);
            final long[] newSizes = store.sizes(dialogId, -1);
            final ArrayList<long[]> newChats = dialogId == 0 ? store.chatsBySize(chatType) : null;
            AndroidUtilities.runOnUIThread(() -> {
                sizes = newSizes;
                chats = newChats;
                if (listView != null) {
                    listView.adapter.update(true);
                }
            });
        });
    }

    private String chatTitle(long did) {
        final MessagesController controller = getMessagesController();
        if (did > 0) {
            final TLRPC.User user = controller.getUser(did);
            return user != null ? UserObject.getUserName(user) : String.valueOf(did);
        }
        final TLRPC.Chat chat = controller.getChat(-did);
        return chat != null ? chat.title : String.valueOf(did);
    }

    @Override
    protected CharSequence getTitle() {
        return dialogId == 0 ? TGHubStrings.storageUsage() : chatTitle(dialogId);
    }

    private static String tabTitle(int chatType) {
        switch (chatType) {
            case TGHubHistorySettings.CHAT_GROUP:
                return TGHubStrings.chatsGroups();
            case TGHubHistorySettings.CHAT_CHANNEL:
                return TGHubStrings.chatsChannels();
            default:
                return TGHubStrings.chatsPrivate();
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (sizes == null) {
            items.add(UItem.asShadow(TGHubStrings.storageUsageInfo()));
            return;
        }
        long total = 0;
        for (long size : sizes) {
            total += size;
        }
        items.add(UItem.asCustom(chart(total)));
        items.add(UItem.asHeader(TGHubStrings.storageTotal() + ": " + AndroidUtilities.formatFileSize(total)));
        if (total == 0) {
            items.add(UItem.asShadow(TGHubStrings.nothingSaved()));
        } else {
            for (int kind : KIND_ORDER) {
                if (sizes[kind] == 0) {
                    continue;
                }
                items.add(UItem.asRoundCheckbox(ID_KIND + kind, TGHubStrings.kind(kind) + " · " + AndroidUtilities.formatFileSize(sizes[kind])).setChecked(selected[kind]));
            }
            items.add(UItem.asButton(ID_CLEAR, R.drawable.msg_clear, TGHubStrings.clearSelected()).red());
            items.add(UItem.asShadow(TGHubStrings.storageUsageInfo()));
        }
        if (dialogId != 0) {
            return;
        }
        items.add(UItem.asHeader(TGHubStrings.chatsBySize()));
        items.add(UItem.asCustom(tabs(), 44));
        if (chats != null && !chats.isEmpty()) {
            for (int i = 0; i < chats.size(); i++) {
                final long[] chat = chats.get(i);
                items.add(UItem.asButton(ID_CHAT + i, chatTitle(chat[0]), AndroidUtilities.formatFileSize(chat[1])));
            }
            items.add(UItem.asShadow(null));
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int id = item.id;
        if (id >= ID_KIND && id < ID_KIND + TGHubHistoryStore.KIND_COUNT) {
            selected[id - ID_KIND] = !selected[id - ID_KIND];
            listView.adapter.update(true);
        } else if (id >= ID_CHAT && chats != null && id - ID_CHAT < chats.size()) {
            presentFragment(new TGHubHistoryStorageActivity(chats.get(id - ID_CHAT)[0]));
        } else if (id == ID_CLEAR) {
            confirmClear();
        }
    }

    /** The diagram by kind, Telegram's storage chart with the selected kinds highlighted. */
    private CacheChart chart(long total) {
        if (chart == null) {
            chart = new CacheChart(getContext(), KIND_ORDER.length, KIND_COLORS, CacheChart.TYPE_CACHE, KIND_PARTICLES);
        }
        final CacheChart.SegmentSize[] segments = new CacheChart.SegmentSize[KIND_ORDER.length];
        for (int i = 0; i < KIND_ORDER.length; i++) {
            segments[i] = CacheChart.SegmentSize.of(sizes[KIND_ORDER[i]], selected[KIND_ORDER[i]]);
        }
        chart.setSegments(total, true, segments);
        return chart;
    }

    /** The tabs of the chats by size: private chats, groups, channels. */
    private View tabs() {
        if (tabsView == null) {
            tabsView = new ViewPagerFixed.TabsView(getContext(), true, 3, getResourceProvider());
            for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
                tabsView.addTab(type, tabTitle(type));
            }
            tabsView.finishAddingTabs();
            tabsView.selectTabWithId(tab, 1f);
            tabsView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, getResourceProvider()));
            tabsView.setDelegate(new ViewPagerFixed.TabsView.TabsViewDelegate() {
                @Override
                public void onPageSelected(int page, boolean forward) {
                    if (page == tab) {
                        return;
                    }
                    tab = page;
                    chats = null;
                    listView.adapter.update(true);
                    load();
                }
            });
        }
        return tabsView;
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void confirmClear() {
        if (getParentActivity() == null) {
            return;
        }
        boolean any = false;
        for (boolean value : selected) {
            any |= value;
        }
        if (!any) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.clearSelected());
        builder.setMessage(TGHubStrings.clearSelectedConfirm());
        builder.setPositiveButton(TGHubStrings.delete(), (dialog, which) -> {
            final int account = currentAccount;
            final boolean[] kinds = selected.clone();
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                TGHubHistoryStore.getInstance(account).clear(dialogId, kinds);
                if (kinds[TGHubHistoryStore.KIND_TEXT]) {
                    TGHubHistory.forget(account);
                }
                load();
            });
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (sizes != null) {
            load();
        }
    }
}
