package org.telegram.tghub;

import android.content.Context;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.PopupSwipeBackLayout;

/**
 * The chat menu's "TGHub" submenu (spec docs/spec/chat-exceptions.md, "Где"): "Удалённые сообщения", the chat's
 * exceptions "Сохранение", "Чтение", "Печатает" with their current values, "Очистить удалённые". An exception opens
 * its three choices in place; choosing one closes the menu.
 */
public class TGHubChatMenu {

    public interface Callback {
        void dismiss();

        void openDeletedMessages();

        void clearDeleted();
    }

    public final ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    private final Context context;
    private final int account;
    private final long dialogId;
    private final boolean deletedItems;
    private final boolean[] exceptions;
    private final PopupSwipeBackLayout swipeBack;
    private final Callback callback;
    private final Theme.ResourcesProvider resourcesProvider;

    /**
     * @param deletedItems whether "Удалённые сообщения" and "Очистить удалённые" are shown
     * @param exceptions which exceptions are shown, by {@link TGHubChatExceptions} kind
     */
    public TGHubChatMenu(Context context, int account, long dialogId, boolean deletedItems, boolean[] exceptions,
                         PopupSwipeBackLayout swipeBack, Callback callback, Theme.ResourcesProvider resourcesProvider) {
        this.context = context;
        this.account = account;
        this.dialogId = dialogId;
        this.deletedItems = deletedItems;
        this.exceptions = exceptions;
        this.swipeBack = swipeBack;
        this.callback = callback;
        this.resourcesProvider = resourcesProvider;
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider);
        windowLayout.setFitItems(true);
        showMain();
    }

    /** The submenu's own list (also when it opens again after a choice was left half way). */
    public void showMain() {
        windowLayout.removeInnerViews();
        final ActionBarMenuSubItem back = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, LocaleController.getString(R.string.Back), false, resourcesProvider);
        back.setOnClickListener(v -> {
            if (swipeBack != null) {
                swipeBack.closeForeground();
            }
        });
        if (deletedItems) {
            final ActionBarMenuSubItem deleted = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_recent, TGHubStrings.deletedMessages(), false, resourcesProvider);
            deleted.setOnClickListener(v -> {
                callback.dismiss();
                callback.openDeletedMessages();
            });
        }
        final int[] icons = {R.drawable.msg_saved, R.drawable.msg_markread, R.drawable.msg_edit};
        for (int kind = TGHubChatExceptions.KIND_SAVE; kind <= TGHubChatExceptions.KIND_TYPING; kind++) {
            if (!exceptions[kind]) {
                continue;
            }
            final int k = kind;
            final ActionBarMenuSubItem item = ActionBarMenuItem.addItem(windowLayout, icons[kind], TGHubStrings.exceptionTitle(kind), false, resourcesProvider);
            item.setSubtext(TGHubStrings.exceptionValue(kind, TGHubChatExceptions.get(account, dialogId, kind)));
            item.setRightIcon(R.drawable.msg_arrowright);
            item.setOnClickListener(v -> showChoices(k));
        }
        if (deletedItems) {
            final ActionBarMenuSubItem clear = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_clear, TGHubStrings.clearDeletedShort(), false, resourcesProvider);
            clear.setOnClickListener(v -> {
                callback.dismiss();
                callback.clearDeleted();
            });
        }
        windowLayout.requestLayout();
    }

    private void showChoices(int kind) {
        windowLayout.removeInnerViews();
        final ActionBarMenuSubItem back = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, TGHubStrings.exceptionTitle(kind), false, resourcesProvider);
        back.setOnClickListener(v -> showMain());
        final int current = TGHubChatExceptions.get(account, dialogId, kind);
        for (int value = TGHubChatExceptions.DEFAULT; value <= TGHubChatExceptions.ALWAYS; value++) {
            final int chosen = value;
            final ActionBarMenuSubItem item = ActionBarMenuItem.addItem(windowLayout, 0, TGHubStrings.exceptionValue(kind, value), true, resourcesProvider);
            item.setChecked(value == current);
            item.setOnClickListener(v -> {
                TGHubChatExceptions.set(account, dialogId, kind, chosen);
                callback.dismiss();
                showMain();
            });
        }
        windowLayout.requestLayout();
    }
}
