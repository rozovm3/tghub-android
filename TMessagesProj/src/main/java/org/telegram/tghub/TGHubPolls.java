package org.telegram.tghub;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

/**
 * "Итоги до голосования": a poll the user has not voted in shows each option's share and votes, when the server sent
 * them. It stays a poll to vote in: the circles and the check boxes are where they were. A quiz's right answer is not
 * marked, and results hidden by the author until the end stay hidden.
 */
public final class TGHubPolls {

    private static final RectF rect = new RectF();
    private static Paint barPaint;
    private static TextPaint textPaint;

    private TGHubPolls() {
    }

    /** `shown`: the official app shows the results by itself (voted, closed, "View results", voting not allowed). */
    public static boolean showsEarly(MessageObject message, boolean shown) {
        if (shown || message == null || message.messageOwner == null || !TGHubInterface.is(TGHubInterface.Option.EARLY_POLL_RESULTS)) {
            return false;
        }
        final TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        if (!(media instanceof TLRPC.TL_messageMediaPoll)) {
            return false;
        }
        final TLRPC.TL_messageMediaPoll poll = (TLRPC.TL_messageMediaPoll) media;
        if (poll.poll == null || poll.poll.closed || poll.poll.hide_results_until_close
            || poll.results == null || poll.results.results == null || poll.results.results.isEmpty() || poll.results.total_voters <= 0) {
            return false;
        }
        for (TLRPC.PollAnswerVoters answer : poll.results.results) {
            if (answer.voters > 0) {
                return true;
            }
        }
        return false;
    }

    /** In place of the line under an option: its bar, of one color for every option, and the share under the circle. */
    public static void drawEarlyBar(Canvas canvas, int percent, float progress, int titleHeight, float width, int textColor, int barColor, float alpha) {
        if (barPaint == null) {
            barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setTypeface(AndroidUtilities.bold());
        }
        final float top = titleHeight + dp(6);
        final float bottom = titleHeight + dp(11);
        final float filled = width * progress;
        barPaint.setColor(ColorUtils.setAlphaComponent(textColor, (int) (16 * alpha)));
        rect.set(Math.max(filled - dp(2), 0), top, width, bottom);
        canvas.drawRoundRect(rect, dp(2), dp(2), barPaint);
        barPaint.setColor(ColorUtils.setAlphaComponent(barColor, (int) (Color.alpha(barColor) * alpha)));
        rect.set(0, top, filled, bottom);
        canvas.drawRoundRect(rect, dp(2), dp(2), barPaint);

        textPaint.setTextSize(dpf2(10));
        textPaint.setColor(ColorUtils.setAlphaComponent(textColor, (int) (Color.alpha(textColor) * alpha)));
        final String text = percent + "%";
        canvas.drawText(text, -dpf2(6.5f) - textPaint.measureText(text), bottom + dpf2(1), textPaint);
    }
}
