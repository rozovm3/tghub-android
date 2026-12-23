package org.telegram.tghub;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

/** A switch with a line of explanation under its title, as many lines as it takes. */
public final class TGHubNoteCheckCell extends TextCheckCell {

    public TGHubNoteCheckCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context, resourcesProvider);
    }

    public static final class Factory extends UItem.UItemFactory<TGHubNoteCheckCell> {
        static { setup(new Factory()); }

        @Override
        public TGHubNoteCheckCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new TGHubNoteCheckCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            final TGHubNoteCheckCell cell = (TGHubNoteCheckCell) view;
            if (cell.itemId == item.id) {
                cell.setChecked(item.checked); // animated
            }
            cell.itemId = item.id;
            cell.setTextAndValueAndCheck(item.text.toString(), item.subtext.toString(), item.checked, true, divider);
        }

        public static UItem of(int id, String title, String note, boolean checked) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = id;
            item.text = title;
            item.subtext = note;
            item.checked = checked;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.checked == b.checked && TextUtils.equals(a.text, b.text) && TextUtils.equals(a.subtext, b.subtext);
        }
    }
}
