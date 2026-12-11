package org.telegram.tghub;

import android.view.View;

import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings ▸ TGHub ▸ Ghost Mode, laid out as AyuGram's screen: a "Ghost Mode N/4" switch that turns
 * every option on or off, and its options as check marks under it (a tap on the row shows them).
 */
public class TGHubGhostModeActivity extends UniversalFragment {

    private static final int ID_GHOST_MODE = 1;
    private static final int ID_OPTION = 100; // + Option.ordinal()

    private boolean expanded;

    private TGHubGhostMode ghostMode() {
        return TGHubGhostMode.getInstance(currentAccount);
    }

    private static String title(TGHubGhostMode.Option option) {
        switch (option) {
            case READ_MESSAGES:
                return TGHubStrings.dontReadMessages();
            case READ_STORIES:
                return TGHubStrings.dontReadStories();
            case ONLINE:
                return TGHubStrings.dontSendOnline();
            case TYPING:
            default:
                return TGHubStrings.dontSendTyping();
        }
    }

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.ghostMode();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final TGHubGhostMode ghostMode = ghostMode();
        final TGHubGhostMode.Option[] options = TGHubGhostMode.Option.values();
        final int enabled = ghostMode.enabledCount();

        items.add(UItem.asHeader(TGHubStrings.ghostMode()));
        items.add(UItem.asExpandableSwitch(ID_GHOST_MODE, TGHubStrings.ghostMode(), enabled + "/" + options.length)
            .setChecked(enabled > 0)
            .setCollapsed(!expanded)
            .setClickCallback(v -> {
                final boolean value = ghostMode.enabledCount() == 0;
                for (TGHubGhostMode.Option option : options) {
                    ghostMode.setEnabled(option, value);
                }
                listView.adapter.update(true);
            }));
        if (expanded) {
            for (TGHubGhostMode.Option option : options) {
                items.add(UItem.asRoundCheckbox(ID_OPTION + option.ordinal(), title(option))
                    .setChecked(ghostMode.isEnabled(option))
                    .setPad(1));
            }
        }
        items.add(UItem.asShadow(TGHubStrings.ghostModeFooter()));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_GHOST_MODE) {
            expanded = !expanded;
            listView.adapter.update(true);
        } else if (item.id >= ID_OPTION && item.id < ID_OPTION + TGHubGhostMode.Option.values().length) {
            final TGHubGhostMode.Option option = TGHubGhostMode.Option.values()[item.id - ID_OPTION];
            ghostMode().setEnabled(option, !ghostMode().isEnabled(option));
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
