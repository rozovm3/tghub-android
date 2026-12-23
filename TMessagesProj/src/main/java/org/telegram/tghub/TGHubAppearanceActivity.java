package org.telegram.tghub;

import android.view.View;

import org.telegram.ui.Cells.AppIconsSelectorCell;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/** Settings ▸ TGHub ▸ "Внешний вид": what the user sees. One value for the whole app (docs/spec/interface.md). */
public class TGHubAppearanceActivity extends UniversalFragment {

    private static final int ID_ID_AND_DC = 1;
    private static final int ID_OPTION = 100; // + TGHubInterface.Option.ordinal()

    private AppIconsSelectorCell appIconsCell;

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.appearance();
    }

    private static UItem check(TGHubInterface.Option option, String title) {
        return UItem.asCheck(ID_OPTION + option.ordinal(), title).setChecked(TGHubInterface.is(option));
    }

    private static UItem check(TGHubInterface.Option option, String title, String note) {
        return TGHubNoteCheckCell.Factory.of(ID_OPTION + option.ordinal(), title, note, TGHubInterface.is(option));
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(TGHubStrings.sectionMessages()));
        items.add(check(TGHubInterface.Option.NO_TAILS, TGHubStrings.noTails()));
        items.add(check(TGHubInterface.Option.HIDE_SHARE_BUTTON, TGHubStrings.hideShareButton()));
        items.add(check(TGHubInterface.Option.FORWARD_COUNT, TGHubStrings.forwardCount()));
        items.add(check(TGHubInterface.Option.ONLINE_DOT, TGHubStrings.onlineDot()));
        items.add(check(TGHubInterface.Option.EARLY_POLL_RESULTS, TGHubStrings.earlyPollResults(), TGHubStrings.earlyPollResultsInfo()));
        items.add(check(TGHubInterface.Option.ZALGO_FILTER, TGHubStrings.zalgoFilter(), TGHubStrings.zalgoFilterInfo()));
        items.add(UItem.asShadow(TGHubStrings.messagesFooter()));

        items.add(UItem.asHeader(TGHubStrings.sectionTimeAndNumbers()));
        items.add(check(TGHubInterface.Option.SECONDS, TGHubStrings.seconds(), TGHubStrings.secondsInfo()));
        items.add(check(TGHubInterface.Option.EXACT_NUMBERS, TGHubStrings.exactNumbers(), TGHubStrings.exactNumbersInfo()));
        items.add(check(TGHubInterface.Option.RELATIVE_LAST_SEEN, TGHubStrings.relativeLastSeen(),
            TGHubStrings.relativeLastSeenInfo(TGHubInterface.is(TGHubInterface.Option.RELATIVE_LAST_SEEN))));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(TGHubStrings.sectionProfile()));
        items.add(UItem.asButton(ID_ID_AND_DC, TGHubStrings.showIdAndDc(), TGHubStrings.idMode(TGHubInterface.idMode())));
        items.add(check(TGHubInterface.Option.HIDE_PHONE, TGHubStrings.hidePhone()));
        items.add(UItem.asShadow(TGHubStrings.profileFooter()));

        if (appIconsCell == null) {
            appIconsCell = new AppIconsSelectorCell(getContext(), this, currentAccount);
        }
        items.add(UItem.asHeader(TGHubStrings.appIcon()));
        items.add(UItem.asCustom(appIconsCell));
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_ID_AND_DC) {
            final ItemOptions options = ItemOptions.makeOptions(this, view);
            for (int mode : new int[]{TGHubInterface.ID_HIDDEN, TGHubInterface.ID_TELEGRAM_API, TGHubInterface.ID_BOT_API}) {
                options.addChecked(TGHubInterface.idMode() == mode, TGHubStrings.idMode(mode), () -> {
                    TGHubInterface.setIdMode(mode);
                    listView.adapter.update(true);
                });
            }
            options.show();
            return;
        }
        final int index = item.id - ID_OPTION;
        final TGHubInterface.Option[] all = TGHubInterface.Option.values();
        if (index < 0 || index >= all.length) {
            return;
        }
        TGHubInterface.set(all[index], !TGHubInterface.is(all[index]));
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
