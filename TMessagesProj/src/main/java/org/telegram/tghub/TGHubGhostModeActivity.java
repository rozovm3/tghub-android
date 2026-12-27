package org.telegram.tghub;

import android.view.HapticFeedbackConstants;
import android.view.View;

import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings ▸ TGHub ▸ Ghost Mode, laid out as AyuGram's screen: a "Ghost Mode N/5" switch that turns
 * every option on or off, its options as check marks under it (a tap on the row shows them; a long
 * press on one locks it against the switch), then the options that shape what Ghost Mode does
 * around the user's own actions.
 */
public class TGHubGhostModeActivity extends UniversalFragment {

    private static final int ID_GHOST_MODE = 1;
    private static final int ID_READ_AFTER_ACTION = 2;
    private static final int ID_SCHEDULED = 3;
    private static final int ID_SUGGEST_STORIES = 4;
    private static final int ID_SHOW_IN_TITLE = 5;
    private static final int ID_EXCEPTIONS = 6;
    private static final int ID_OPTION = 100; // + Option.ordinal()
    private static final int ID_SILENT = 200; // + TGHubGhostMode.SILENT_*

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
                return TGHubStrings.dontSendTyping();
            case OFFLINE:
            default:
                return TGHubStrings.sendOfflineAfterOnline();
        }
    }

    private static TGHubGhostMode.Option option(UItem item) {
        final TGHubGhostMode.Option[] options = TGHubGhostMode.Option.values();
        if (item.id >= ID_OPTION && item.id < ID_OPTION + options.length) {
            return options[item.id - ID_OPTION];
        }
        return null;
    }

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.ghostMode();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true); // the number of chat exceptions
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final TGHubGhostMode ghostMode = ghostMode();
        final TGHubGhostMode.Option[] options = TGHubGhostMode.Option.values();

        items.add(UItem.asHeader(TGHubStrings.ghostMode()));
        items.add(UItem.asExpandableSwitch(ID_GHOST_MODE, TGHubStrings.ghostMode(), ghostMode.enabledCount() + "/" + options.length)
            .setChecked(ghostMode.isGhostModeActive())
            .setCollapsed(!expanded)
            .setClickCallback(v -> {
                if (ghostMode.isGhostModeActive()) {
                    TGHubSyncUi.askGhostOff(this, currentAccount, TGHubStrings.turnGhostModeOffQuestion(), everywhere -> {
                        ghostMode.setGhostMode(false, everywhere);
                        listView.adapter.update(true);
                    });
                } else {
                    ghostMode.setGhostMode(true, true);
                }
                listView.adapter.update(true);
            }));
        if (expanded) {
            for (TGHubGhostMode.Option option : options) {
                final String title = ghostMode.isLocked(option) ? title(option) + " 🔒" : title(option);
                items.add(UItem.asRoundCheckbox(ID_OPTION + option.ordinal(), title)
                    .setChecked(ghostMode.isEnabled(option))
                    .setPad(1));
            }
        }
        items.add(TGHubHistoryActivity.exceptions(ID_EXCEPTIONS, currentAccount));
        items.add(UItem.asShadow(TGHubStrings.lockHint() + "\n\n" + TGHubStrings.ghostModeFooter()));

        items.add(UItem.asCheck(ID_READ_AFTER_ACTION, TGHubStrings.readAfterAction()).setChecked(ghostMode.readAfterAction()));
        items.add(UItem.asShadow(TGHubStrings.readAfterActionFooter()));

        items.add(UItem.asCheck(ID_SCHEDULED, TGHubStrings.useScheduledMessages()).setChecked(ghostMode.useScheduledMessages()));
        items.add(UItem.asShadow(TGHubStrings.useScheduledMessagesFooter()));

        items.add(UItem.asHeader(TGHubStrings.sendWithoutSound()));
        final int silent = ghostMode.sendWithoutSound();
        items.add(UItem.asRadio(ID_SILENT + TGHubGhostMode.SILENT_NEVER, TGHubStrings.sendWithoutSoundNever()).setChecked(silent == TGHubGhostMode.SILENT_NEVER));
        items.add(UItem.asRadio(ID_SILENT + TGHubGhostMode.SILENT_IN_GHOST_MODE, TGHubStrings.sendWithoutSoundInGhostMode()).setChecked(silent == TGHubGhostMode.SILENT_IN_GHOST_MODE));
        items.add(UItem.asRadio(ID_SILENT + TGHubGhostMode.SILENT_ALWAYS, TGHubStrings.sendWithoutSoundAlways()).setChecked(silent == TGHubGhostMode.SILENT_ALWAYS));
        items.add(UItem.asShadow(null));

        items.add(UItem.asCheck(ID_SUGGEST_STORIES, TGHubStrings.suggestGhostModeForStories()).setChecked(ghostMode.suggestForStories()));
        items.add(UItem.asShadow(TGHubStrings.suggestGhostModeForStoriesFooter()));

        items.add(UItem.asCheck(ID_SHOW_IN_TITLE, TGHubStrings.showGhostInTitle()).setChecked(ghostMode.showInTitle()));
        items.add(UItem.asShadow(TGHubStrings.showGhostInTitleFooter()));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final TGHubGhostMode ghostMode = ghostMode();
        final TGHubGhostMode.Option option = option(item);
        if (item.id == ID_GHOST_MODE) {
            expanded = !expanded;
        } else if (item.id == ID_EXCEPTIONS) {
            presentFragment(new TGHubChatExceptionsActivity());
            return;
        } else if (option != null) {
            if (ghostMode.isEnabled(option)) {
                TGHubSyncUi.askGhostOff(this, currentAccount, TGHubStrings.turnGhostOptionOffQuestion(title(option)), everywhere -> {
                    ghostMode.setEnabled(option, false, everywhere);
                    listView.adapter.update(true);
                });
            } else {
                ghostMode.setEnabled(option, true);
            }
        } else if (item.id == ID_READ_AFTER_ACTION) {
            final boolean value = !ghostMode.readAfterAction();
            ghostMode.setReadAfterAction(value);
            // As in AyuGram: reading the chat at the moment of sending would show what the delay hides.
            if (value) {
                ghostMode.setUseScheduledMessages(false);
            }
        } else if (item.id == ID_SCHEDULED) {
            final boolean value = !ghostMode.useScheduledMessages();
            ghostMode.setUseScheduledMessages(value);
            if (value) {
                ghostMode.setReadAfterAction(false);
            }
        } else if (item.id == ID_SUGGEST_STORIES) {
            ghostMode.setSuggestForStories(!ghostMode.suggestForStories());
        } else if (item.id == ID_SHOW_IN_TITLE) {
            ghostMode.setShowInTitle(!ghostMode.showInTitle());
        } else if (item.id >= ID_SILENT && item.id <= ID_SILENT + TGHubGhostMode.SILENT_ALWAYS) {
            ghostMode.setSendWithoutSound(item.id - ID_SILENT);
        } else {
            return;
        }
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        final TGHubGhostMode.Option option = option(item);
        if (option == null) {
            return false;
        }
        final TGHubGhostMode ghostMode = ghostMode();
        ghostMode.setLocked(option, !ghostMode.isLocked(option));
        try {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        } catch (Exception ignored) {
        }
        listView.adapter.update(true);
        return true;
    }
}
