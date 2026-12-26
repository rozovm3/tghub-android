package org.telegram.tghub;

import android.util.TypedValue;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.Components.AnimatedTextView;

/**
 * The row with a counter, an arrow and a switch ({@code TextCheckCell2.setCollapseArrow}): Telegram puts the counter
 * after the title however long that is, so on a narrow screen it ran into the switch. A title that leaves no room for it
 * becomes smaller, and only then is cut.
 */
public final class TGHubRowFit {

    private static final float SIZE = 16, LEAST = 13;
    /** In dp: the title's margins, the switch with its line, and the arrow. */
    private static final int START = 21, END = 64, SWITCH = 76, GAP = 8, ARROW = 16;

    private TGHubRowFit() {
    }

    /** Hook in {@code TextCheckCell2.onMeasure}. {@code counter}: null if there is none now. */
    public static void fit(TextView title, AnimatedTextView counter, int width) {
        final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) title.getLayoutParams();
        int end = AndroidUtilities.dp(END);
        float size = SIZE;
        if (counter != null) {
            final int needed = AndroidUtilities.dp(SWITCH + GAP + ARROW + GAP / 2) + (int) Math.ceil(counter.getDrawable().getAnimateToWidth());
            final float room = width - AndroidUtilities.dp(START) - needed;
            final float text = title.getPaint().measureText(title.getText().toString()) / title.getTextSize() * AndroidUtilities.dpf2(SIZE);
            if (text > room) {
                end = needed;
                size = size(text, room);
            }
        }
        if (LocaleController.isRTL) {
            params.leftMargin = end;
        } else {
            params.rightMargin = end;
        }
        if (Math.abs(title.getTextSize() - AndroidUtilities.dpf2(size)) > 0.1f) {
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        }
    }

    /** A little smaller than would just fit: the width does not follow the size exactly. */
    static float size(float text, float room) {
        return Math.max(LEAST, Math.min(SIZE, SIZE * room / text * 0.99f));
    }
}
