package org.telegram.ui.Stories;

import android.content.Context;

import org.telegram.messenger.UserConfig;
import org.telegram.tghub.TGHubGhostMode;
import org.telegram.tghub.TGHubStrings;
import org.telegram.ui.ActionBar.AlertDialog;

import java.util.LinkedHashMap;
import java.util.WeakHashMap;

/**
 * TGHub Ghost Mode, "Suggest Ghost Mode for stories": the first story view of an opened story screen
 * is held while the user is asked whether to send views. Views asked for meanwhile wait; the answer
 * either turns "Don't read stories" on (they are then marked seen on the phone only) or lets them
 * through. One question per opened screen; the story stands still while it is shown (StoryViewer
 * pauses for its dialog). Own stories are never asked about.
 */
final class TGHubStoryViewPrompt {

    private static final class State {
        boolean answered;
        /** The views that wait, one check per story holder (asked again on every progress tick). */
        LinkedHashMap<Object, Runnable> held;
    }

    /** Keyed by the screen's pager, made anew each time a story screen opens. */
    private static final WeakHashMap<Object, State> states = new WeakHashMap<>();

    private TGHubStoryViewPrompt() {
    }

    /**
     * Hook in {@code PeerStoriesView.StoryItemHolder.checkSendView}, before a view is marked:
     * whether it waits for the answer. {@code retry} runs {@code holder}'s check again once answered.
     */
    static boolean holds(StoryViewer viewer, int account, long dialogId, Context context, Object holder, Runnable retry) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(account);
        if (!ghostMode.suggestForStories() || ghostMode.dontReadStories() || viewer == null || viewer.storiesViewPager == null
            || context == null || dialogId == UserConfig.getInstance(account).getClientUserId()) {
            return false;
        }
        State state = states.get(viewer.storiesViewPager);
        if (state == null) {
            state = new State();
            states.put(viewer.storiesViewPager, state);
        }
        if (state.answered) {
            return false;
        }
        if (state.held != null) {
            state.held.put(holder, retry);
            return true;
        }
        state.held = new LinkedHashMap<>();
        state.held.put(holder, retry);

        final State asked = state;
        final AlertDialog dialog = new AlertDialog.Builder(context, viewer.getResourceProvider())
            .setTitle(TGHubStrings.ghostMode())
            .setMessage(TGHubStrings.storyPromptText())
            .setPositiveButton(TGHubStrings.storyPromptHide(), (d, which) -> finish(asked, account, true))
            .setNegativeButton(TGHubStrings.storyPromptView(), (d, which) -> finish(asked, account, false))
            .create();
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        if (!viewer.showDialog(dialog)) {
            state.held = null;
            state.answered = true;
            return false;
        }
        return true;
    }

    private static void finish(State state, int account, boolean hide) {
        if (state.answered) {
            return;
        }
        state.answered = true;
        if (hide) {
            // Before the held views go out, so none reaches the server.
            TGHubGhostMode.getInstance(account).setEnabled(TGHubGhostMode.Option.READ_STORIES, true);
        }
        final LinkedHashMap<Object, Runnable> held = state.held;
        state.held = null;
        if (held != null) {
            for (Runnable retry : held.values()) {
                retry.run();
            }
        }
    }
}
