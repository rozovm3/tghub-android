package org.telegram.tghub;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.TranslateController;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.TranslateAlert2;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.LanguageSelectActivity;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;
import java.util.HashSet;

/** Settings ▸ TGHub ▸ "Поведение": what the app does. One value for the whole app (docs/spec/interface.md). */
public class TGHubBehaviorActivity extends UniversalFragment {

    private static final int ID_MENU_ITEMS = 1;
    private static final int ID_TRANSLATE_TO = 2;
    private static final int ID_TRANSLATION_SETTINGS = 3;
    private static final int ID_BACKGROUND = 4;
    private static final int ID_BACKGROUND_BATTERY = 5;
    private static final int ID_BACKGROUND_AUTOSTART = 6;
    private static final int ID_TIMES_CLEAR = 7;
    private static final int ID_OPTION = 100; // + TGHubInterface.Option.ordinal()

    /** The rows' ids in the search of Settings, far from upstream's; + the option's place. */
    private static final int SEARCH_ID = TGHubSettingsActivity.SETTINGS_ROW_ID;

    private boolean expanded;
    private TGHubInterface.Option shownFirst;

    /** This screen, scrolled to a row that lights up for a moment. */
    private static TGHubBehaviorActivity at(TGHubInterface.Option option) {
        final TGHubBehaviorActivity screen = new TGHubBehaviorActivity();
        screen.shownFirst = option;
        return screen;
    }

    /** For the search of Settings: "Онлайн и прочтение" (null), or one of its switches. */
    public static ProfileActivity.SearchAdapter.SearchResult searchResult(BaseFragment from, TGHubInterface.Option option) {
        final String title = option == null ? TGHubStrings.sectionTimes() : option == TGHubInterface.Option.SAVE_LAST_SEEN ? TGHubStrings.saveLastSeen() : TGHubStrings.saveReadDates();
        return new ProfileActivity.SearchAdapter.SearchResult(SEARCH_ID + (option == null ? 0 : 1 + option.ordinal()), title, null, TGHubStrings.tghub(), TGHubStrings.behavior(), R.drawable.msg_settings,
            () -> from.presentFragment(at(option == null ? TGHubInterface.Option.SAVE_LAST_SEEN : option)));
    }

    @Override
    public View createView(Context context) {
        final View view = super.createView(context);
        if (shownFirst != null) {
            final int id = ID_OPTION + shownFirst.ordinal();
            shownFirst = null;
            listView.highlightRow(() -> {
                final int position = listView.findPositionByItemId(id);
                listView.layoutManager.scrollToPositionWithOffset(position, dp(60));
                return position;
            });
        }
        return view;
    }

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.behavior();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null) {
            listView.adapter.update(false); // the app's language may have changed
        }
    }

    private static UItem check(TGHubInterface.Option option, String title) {
        return UItem.asCheck(ID_OPTION + option.ordinal(), title).setChecked(TGHubInterface.is(option));
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(TGHubStrings.sectionMessageMenu()));
        items.add(UItem.asExpandableSwitch(ID_MENU_ITEMS, TGHubStrings.menuItems(), TGHubInterface.enabledMenuItems() + "/" + TGHubInterface.MENU_ITEMS.length)
            .setChecked(TGHubInterface.enabledMenuItems() > 0)
            .setCollapsed(!expanded)
            .setClickCallback(v -> {
                final boolean on = TGHubInterface.enabledMenuItems() == 0;
                for (TGHubInterface.Option option : TGHubInterface.MENU_ITEMS) {
                    TGHubInterface.set(option, on);
                }
                listView.adapter.update(true);
            }));
        if (expanded) {
            for (TGHubInterface.Option option : TGHubInterface.MENU_ITEMS) {
                items.add(UItem.asRoundCheckbox(ID_OPTION + option.ordinal(), TGHubStrings.menuItem(option))
                    .setChecked(TGHubInterface.is(option))
                    .setPad(1));
            }
        }
        items.add(check(TGHubInterface.Option.GROUP_MENU, TGHubStrings.groupMenu()));
        items.add(UItem.asShadow(TGHubStrings.messageMenuFooter()));

        items.add(UItem.asHeader(TGHubStrings.archive()));
        items.add(check(TGHubInterface.Option.HIDE_ARCHIVE, TGHubStrings.hideArchive()));
        items.add(check(TGHubInterface.Option.ARCHIVE_ON_PULL, TGHubStrings.archiveOnPull()).setEnabled(!TGHubArchive.isHidden()));
        items.add(check(TGHubInterface.Option.NO_UNARCHIVE_SWIPE, TGHubStrings.noUnarchiveSwipe()));
        items.add(UItem.asShadow(TGHubStrings.archiveFooter()));

        items.add(UItem.asHeader(TGHubStrings.sectionTimes()));
        items.add(check(TGHubInterface.Option.SAVE_LAST_SEEN, TGHubStrings.saveLastSeen()));
        items.add(check(TGHubInterface.Option.SAVE_READ_DATES, TGHubStrings.saveReadDates()));
        if (TGHubTimes.any()) {
            items.add(UItem.asButton(ID_TIMES_CLEAR, R.drawable.msg_clear, TGHubStrings.clearTimes()).red());
        }
        items.add(UItem.asShadow(TGHubStrings.timesFooter()));

        items.add(UItem.asHeader(TGHubStrings.sectionNotifications()));
        items.add(TGHubNoteCheckCell.Factory.of(ID_OPTION + TGHubInterface.Option.INSTANT_NOTIFICATIONS.ordinal(), TGHubStrings.instantNotifications(),
            TGHubStrings.instantNotificationsInfo(), TGHubInterface.is(TGHubInterface.Option.INSTANT_NOTIFICATIONS)));
        items.add(check(TGHubInterface.Option.VIBRATION, TGHubStrings.vibration()));
        items.add(UItem.asShadow(null));

        items.add(TGHubNoteCheckCell.Factory.of(ID_BACKGROUND, TGHubStrings.background(), TGHubStrings.backgroundInfo(), TGHubBackground.isOn()));
        String hint = null;
        if (TGHubBackground.isOn()) {
            if (TGHubBackground.isRestricted()) {
                items.add(UItem.asButton(ID_BACKGROUND_BATTERY, TGHubStrings.backgroundBattery()));
                hint = TGHubStrings.backgroundRestricted();
            }
            if (TGHubBackground.hasAutostart()) {
                items.add(UItem.asButton(ID_BACKGROUND_AUTOSTART, TGHubStrings.backgroundAutostart()));
                hint = (hint == null ? "" : hint + "\n\n") + TGHubStrings.backgroundAutostartInfo();
            }
            if (TGHubBackground.hasRecentsLock()) {
                hint = (hint == null ? "" : hint + "\n\n") + TGHubStrings.backgroundLockInfo();
            }
        }
        items.add(UItem.asShadow(hint));

        items.add(UItem.asHeader(TGHubStrings.sectionTranslation()));
        final String language = chosenLanguage();
        items.add(UItem.asButton(ID_TRANSLATE_TO, TGHubStrings.translateTo(), language == null ? TGHubStrings.appLanguage() : languageName(language)));
        items.add(UItem.asButton(ID_TRANSLATION_SETTINGS, TGHubStrings.translationSettings()));
        items.add(UItem.asShadow(null));
    }

    /** The language the official translation window remembers; null when it follows the app's. */
    private static String chosenLanguage() {
        return MessagesController.getGlobalMainSettings().getString("translate_to_language", null);
    }

    private static String languageName(String code) {
        final String name = TranslateAlert2.languageName(code);
        return TextUtils.isEmpty(name) ? code : TranslateAlert2.capitalFirst(name);
    }

    private void chooseLanguage(View view) {
        final String chosen = chosenLanguage();
        final ItemOptions options = ItemOptions.makeOptions(this, view);
        options.addChecked(chosen == null, TGHubStrings.appLanguage(), () -> {
            TranslateAlert2.resetToLanguage();
            listView.adapter.update(true);
        });
        final HashSet<String> added = new HashSet<>();
        for (LocaleController.LocaleInfo locale : TranslateController.getLocales()) {
            final String code = locale.pluralLangCode;
            if (TextUtils.isEmpty(code) || TextUtils.isEmpty(TranslateAlert2.languageName(code)) || !added.add(code)) {
                continue;
            }
            options.addChecked(code.equals(chosen), languageName(code), () -> {
                TranslateAlert2.setToLanguage(code);
                listView.adapter.update(true);
            });
        }
        options.setMaxHeight(dp(420)).show();
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_MENU_ITEMS) {
            expanded = !expanded;
            listView.adapter.update(true);
            return;
        } else if (item.id == ID_BACKGROUND) {
            TGHubBackground.set(!TGHubBackground.isOn());
            listView.adapter.update(true);
            if (TGHubBackground.isOn() && TGHubBackground.isRestricted()) {
                TGHubBackground.askUnrestricted(getParentActivity());
            }
            return;
        } else if (item.id == ID_BACKGROUND_BATTERY) {
            TGHubBackground.askUnrestricted(getParentActivity());
            return;
        } else if (item.id == ID_BACKGROUND_AUTOSTART) {
            TGHubBackground.openAutostart(getParentActivity());
            return;
        } else if (item.id == ID_TRANSLATE_TO) {
            chooseLanguage(view);
            return;
        } else if (item.id == ID_TRANSLATION_SETTINGS) {
            presentFragment(new LanguageSelectActivity());
            return;
        } else if (item.id == ID_TIMES_CLEAR) {
            confirmClearTimes();
            return;
        }
        final int index = item.id - ID_OPTION;
        final TGHubInterface.Option[] all = TGHubInterface.Option.values();
        if (index < 0 || index >= all.length) {
            return;
        }
        final TGHubInterface.Option option = all[index];
        if (option == TGHubInterface.Option.ARCHIVE_ON_PULL && TGHubArchive.isHidden()) {
            return;
        }
        TGHubInterface.set(option, !TGHubInterface.is(option));
        listView.adapter.update(true);
    }

    private void confirmClearTimes() {
        if (getParentActivity() == null) {
            return;
        }
        final AlertDialog dialog = new AlertDialog.Builder(getParentActivity())
            .setTitle(TGHubStrings.clearTimes())
            .setMessage(TGHubStrings.clearTimesConfirm())
            .setPositiveButton(TGHubStrings.clearTimes(), (d, which) -> TGHubTimes.clear(() -> {
                if (listView != null) {
                    listView.adapter.update(true);
                }
            }))
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create();
        showDialog(dialog);
        dialog.redPositive();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
