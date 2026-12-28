package org.telegram.tghub;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.ViewPagerFixed;

import java.util.ArrayList;
import java.util.Collection;

/**
 * "Исключения чатов" (spec docs/spec/chat-exceptions.md, "Список исключений"): every chat of this account with an
 * exception, by kind and by name; a tap opens the exceptions of one, "Сбросить все" resets what is on the screen.
 */
public class TGHubChatExceptionsActivity extends UniversalFragment {

    private static final int ID_RESET = 1, ID_CHAT = 100;
    private static final int MENU_SEARCH = 1;

    /** A chat with what is set for it. */
    public static final class Chat extends UItem.UItemFactory<UserCell> {
        static { setup(new Chat()); }

        @Override
        public UserCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new UserCell(context, 6, 0, false, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            final TGHubExceptionList.Row row = (TGHubExceptionList.Row) item.object;
            final UserCell cell = (UserCell) view;
            cell.setCurrentId((int) (row.dialogId & 0x7fffffff)); // the colour of a photo that is not known
            cell.setData(row.peer, title(row), row.summary(), 0, divider);
        }

        static UItem of(int id, TGHubExceptionList.Row row) {
            final UItem item = UItem.ofFactory(Chat.class);
            item.id = id;
            item.object = row;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return ((TGHubExceptionList.Row) a.object).dialogId == ((TGHubExceptionList.Row) b.object).dialogId;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            final TGHubExceptionList.Row first = (TGHubExceptionList.Row) a.object, second = (TGHubExceptionList.Row) b.object;
            return first.peer == second.peer && first.summary().equals(second.summary());
        }
    }

    /** With a lock before the name of a secret chat, and the number of a chat that is not known here. */
    static CharSequence title(TGHubExceptionList.Row row) {
        final String known = row.name(), name = known != null ? AndroidUtilities.removeDiacritics(known) : TGHubStrings.unknownChat() + " " + number(row.dialogId);
        if (!row.secret) {
            return name;
        }
        final SpannableStringBuilder text = new SpannableStringBuilder("x ").append(name);
        final ColoredImageSpan lock = new ColoredImageSpan(R.drawable.list_secret);
        lock.setColorKey(Theme.key_chats_secretIcon);
        text.setSpan(lock, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    static String number(long dialogId) {
        return Long.toString(org.telegram.messenger.DialogObject.isEncryptedDialog(dialogId) ? org.telegram.messenger.DialogObject.getEncryptedChatId(dialogId) : Math.abs(dialogId));
    }

    private int kind = TGHubExceptionList.ALL;
    private String query;
    /** Null until they are read. */
    private ArrayList<TGHubExceptionList.Row> rows;
    private ArrayList<TGHubExceptionList.Row> shown = new ArrayList<>();
    private ViewPagerFixed.TabsView tabsView;
    private final Runnable changed = this::load;

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.chatExceptions();
    }

    @Override
    public boolean onFragmentCreate() {
        TGHubChatExceptions.listen(changed);
        load();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        TGHubChatExceptions.unlisten(changed);
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        tabsView = null;
        final View view = super.createView(context);
        final ActionBarMenuItem searchItem = actionBar.createMenu().addItem(MENU_SEARCH, R.drawable.outline_header_search).setIsSearchField(true)
            .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                @Override
                public void onSearchCollapse() {
                    query = null;
                    update();
                }

                @Override
                public void onTextChanged(EditText editText) {
                    query = editText.getText().toString();
                    update();
                }
            });
        searchItem.setSearchFieldHint(TGHubStrings.search());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        return view;
    }

    private void load() {
        final int account = currentAccount;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<TGHubExceptionList.Row> loaded = TGHubExceptionList.load(account);
            AndroidUtilities.runOnUIThread(() -> {
                rows = loaded;
                update();
            });
        });
    }

    private void update() {
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    private View tabs() {
        if (tabsView == null) {
            tabsView = new ViewPagerFixed.TabsView(getContext(), true, 3, getResourceProvider());
            tabsView.addTab(TGHubExceptionList.ALL + 1, TGHubStrings.exceptionsAll());
            for (int one = TGHubChatExceptions.KIND_SAVE; one <= TGHubChatExceptions.KIND_TYPING; one++) {
                tabsView.addTab(one + 1, TGHubStrings.exceptionTitle(one));
            }
            tabsView.finishAddingTabs();
            tabsView.selectTabWithId(kind + 1, 1f);
            tabsView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, getResourceProvider()));
            tabsView.setDelegate(new ViewPagerFixed.TabsView.TabsViewDelegate() {
                @Override
                public void onPageSelected(int page, boolean forward) {
                    kind = page - 1;
                    update();
                }
            });
        }
        return tabsView;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        shown = new ArrayList<>();
        if (rows == null) {
            return;
        }
        if (rows.isEmpty()) {
            items.add(UItem.asShadow(TGHubStrings.exceptionsNone()));
            return;
        }
        items.add(UItem.asCustom(tabs(), 44));
        shown = TGHubExceptionList.shown(rows, kind, query);
        if (shown.isEmpty()) {
            items.add(UItem.asShadow(TextUtils.isEmpty(query) ? TGHubStrings.exceptionsNone() : LocaleController.getString(R.string.NoResult)));
            return;
        }
        for (int i = 0; i < shown.size(); i++) {
            items.add(Chat.of(ID_CHAT + i, shown.get(i)));
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(ID_RESET, R.drawable.msg_reset, TGHubStrings.exceptionsResetAll()).red());
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_RESET) {
            final ArrayList<TGHubExceptionList.Row> chosen = shown;
            final int which = kind;
            ask(this, TGHubStrings.exceptionsResetQuestion(chosen.size()), TGHubStrings.exceptionsResetAll(), chosen, which, () -> TGHubExceptionList.reset(currentAccount, chosen, which));
        } else if (item.object instanceof TGHubExceptionList.Row) {
            presentFragment(new TGHubChatExceptionActivity(((TGHubExceptionList.Row) item.object).dialogId));
        }
    }

    /** What the reset means, with a warning if the others will see more than now. */
    static void ask(BaseFragment fragment, String title, String button, Collection<TGHubExceptionList.Row> rows, int kind, Runnable reset) {
        if (fragment.getParentActivity() == null || rows.isEmpty()) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final StringBuilder text = new StringBuilder(TGHubStrings.exceptionsResetInfo());
        final TGHubExceptionList.Weaker weaker = TGHubExceptionList.weaker(account, rows, kind);
        if (weaker.always > 0) {
            text.append("\n\n").append(TGHubStrings.exceptionsResetWeaker(weaker.always));
        }
        if (weaker.onAction > 0) {
            text.append("\n\n").append(TGHubStrings.exceptionsResetReadsOnAction(weaker.onAction));
        }
        if (TGHubSync.getInstance(account).isMember() && TGHubExceptionList.staysElsewhere(rows, kind)) {
            text.append("\n\n").append(TGHubStrings.exceptionsStayElsewhere());
        }
        final AlertDialog dialog = new AlertDialog.Builder(fragment.getParentActivity())
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(button, (d, which) -> reset.run())
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create();
        fragment.showDialog(dialog);
        dialog.redPositive();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
