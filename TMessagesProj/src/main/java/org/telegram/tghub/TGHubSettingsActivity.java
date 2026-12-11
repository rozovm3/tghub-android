package org.telegram.tghub;

import android.view.View;

import org.telegram.messenger.R;
import org.telegram.ui.Cells.AppIconsSelectorCell;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings ▸ TGHub: our own settings in one place, as AyuGram keeps its own. New features add
 * their rows here.
 */
public class TGHubSettingsActivity extends UniversalFragment {

    /** The row's id in Settings, far from upstream's (1–25). */
    public static final int SETTINGS_ROW_ID = 0x7647;
    public static final int SETTINGS_ICON_TOP = 0xFFFF9000;
    public static final int SETTINGS_ICON_BOTTOM = 0xFFC96F00;

    private static final int ID_GHOST_MODE = 1;

    private AppIconsSelectorCell appIconsCell;

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.tghub();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null) {
            listView.adapter.update(false);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(currentAccount);
        items.add(UItem.asButton(ID_GHOST_MODE, R.drawable.ghost, TGHubStrings.ghostMode(),
            ghostMode.enabledCount() + "/" + TGHubGhostMode.Option.values().length));
        items.add(UItem.asShadow(null));

        if (appIconsCell == null) {
            appIconsCell = new AppIconsSelectorCell(getContext(), this, currentAccount);
        }
        items.add(UItem.asHeader(TGHubStrings.appIcon()));
        items.add(UItem.asCustom(appIconsCell));
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_GHOST_MODE) {
            presentFragment(new TGHubGhostModeActivity());
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
