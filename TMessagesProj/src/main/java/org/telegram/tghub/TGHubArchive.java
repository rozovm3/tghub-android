package org.telegram.tghub;

import android.os.Bundle;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;
import java.util.Collections;

/**
 * "Поведение ▸ Архив". Hiding is a matter of the chat list alone: the archive's row stays in the app's own lists, so
 * the counters, the search and the archive itself work as before.
 */
public final class TGHubArchive {

    private static ArrayList<TLRPC.Dialog> withoutArchive;

    private TGHubArchive() {
    }

    public static boolean isHidden() {
        return TGHubInterface.is(TGHubInterface.Option.HIDE_ARCHIVE);
    }

    /** Hook in {@code DialogsActivity.getDialogsArray}: the list without the archive's row. Asked many times a frame, so the last copy is kept while it is right. */
    public static ArrayList<TLRPC.Dialog> visible(ArrayList<TLRPC.Dialog> dialogs, boolean onlySelect, int folderId) {
        if (onlySelect || folderId != 0 || dialogs == null || dialogs.isEmpty() || !isHidden() || !contains(dialogs)) {
            return dialogs;
        }
        if (withoutArchive == null || !matches(dialogs, withoutArchive)) {
            final ArrayList<TLRPC.Dialog> copy = new ArrayList<>(dialogs.size());
            for (int i = 0; i < dialogs.size(); i++) {
                if (!(dialogs.get(i) instanceof TLRPC.TL_dialogFolder)) {
                    copy.add(dialogs.get(i));
                }
            }
            withoutArchive = copy;
        }
        return withoutArchive;
    }

    private static boolean contains(ArrayList<TLRPC.Dialog> dialogs) {
        for (int i = 0; i < dialogs.size(); i++) {
            if (dialogs.get(i) instanceof TLRPC.TL_dialogFolder) { // among the first ones
                return true;
            }
        }
        return false;
    }

    private static boolean matches(ArrayList<TLRPC.Dialog> dialogs, ArrayList<TLRPC.Dialog> copy) {
        int j = 0;
        for (int i = 0; i < dialogs.size(); i++) {
            final TLRPC.Dialog dialog = dialogs.get(i);
            if (dialog instanceof TLRPC.TL_dialogFolder) {
                continue;
            }
            if (j >= copy.size() || copy.get(j) != dialog) {
                return false;
            }
            j++;
        }
        return j == copy.size();
    }

    /** Hook in {@code DialogsAdapter.moveDialogs}: pinned chats swapped in the copy are swapped in the app's list too. */
    public static void afterMove(ArrayList<TLRPC.Dialog> shown, ArrayList<TLRPC.Dialog> source, TLRPC.Dialog from, TLRPC.Dialog to) {
        if (shown != withoutArchive || shown == source) {
            return;
        }
        final int fromIndex = source.indexOf(from);
        final int toIndex = source.indexOf(to);
        if (fromIndex >= 0 && toIndex >= 0) {
            Collections.swap(source, fromIndex, toIndex);
        }
    }

    /** Hook after a chat was archived by a swipe: "2", the archive's row came with it, is "1" when the row is not shown. */
    public static int addedToArchive(int added) {
        return added == 2 && isHidden() ? 1 : added;
    }

    /** "Открывать архив при вытягивании", for an archive above the list. */
    public static boolean opensOnPull() {
        return TGHubInterface.is(TGHubInterface.Option.ARCHIVE_ON_PULL) && !isHidden();
    }

    public static void open(DialogsActivity dialogs) {
        final Bundle args = new Bundle();
        args.putInt("folderId", 1);
        dialogs.presentFragment(new DialogsActivity(args));
    }

    /** Hook in the ⋮ menu of the chat list: the way into a hidden archive. */
    public static void addTo(ItemOptions options, DialogsActivity dialogs, int account) {
        if (isHidden() && MessagesController.getInstance(account).dialogs_dict.get(DialogObject.makeFolderDialogId(1)) != null) {
            options.add(R.drawable.msg_archive, TGHubStrings.archive(), () -> open(dialogs));
        }
    }

    /** "Отключить жест «Вернуть»": in the archive a swipe does nothing. A community has its own swipe. */
    public static boolean refusesSwipe(int folderId, int account, long dialogId) {
        return folderId == 1 && TGHubInterface.is(TGHubInterface.Option.NO_UNARCHIVE_SWIPE) && !ChatObject.isCommunity(account, dialogId);
    }
}
