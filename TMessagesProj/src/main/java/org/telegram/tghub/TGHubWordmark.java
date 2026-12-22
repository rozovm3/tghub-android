package org.telegram.tghub;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.Spanned;
import android.text.style.ImageSpan;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;

/**
 * TGHub: the app's name as a wordmark, where Telegram draws its "Telegram" wordmark (the chat list's title, the
 * intro's first page). White text, so the screens' MULTIPLY color filters tint it as they tinted Telegram's.
 * In the chat list's title a ghost in the icon's orange follows it while Ghost Mode is on ({@link TGHubGhostTitle}).
 */
public class TGHubWordmark extends Drawable {

    private static final String TEXT = "TGHub";
    // Telegram's wordmark: the capitals take ~77% of its height, the rest is the descender of its "g".
    private static final float CAPS = 0.77f;
    private static final float CAP_HEIGHT_OF_TEXT_SIZE = 0.711f; // Roboto

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int height, textWidth, minWidth;

    private static final int GHOST_COLOR = 0xffff9000; // the icon's orange
    private static final float GHOST_GAP_DP = 6;
    private static final float GHOST_BOX = 24; // the units of ghostPath()
    private static final float GHOST_SIZE = 1.15f; // of the capitals' height
    private static Path ghostPath;
    private final Paint ghostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean ghost;

    /**
     * @param heightDp the height of the wordmark it replaces
     * @param minWidthDp the width of the box it replaces, when its view lays out by it (0: the text's width).
     *                   The text is drawn at the left of the box.
     */
    public static TGHubWordmark create(float heightDp, float minWidthDp) {
        return new TGHubWordmark(heightDp, minWidthDp);
    }

    private TGHubWordmark(float heightDp, float minWidthDp) {
        height = AndroidUtilities.dp(heightDp);
        paint.setColor(0xffffffff);
        paint.setTypeface(AndroidUtilities.bold());
        paint.setTextSize(height * CAPS / CAP_HEIGHT_OF_TEXT_SIZE);
        textWidth = (int) Math.ceil(paint.measureText(TEXT));
        minWidth = AndroidUtilities.dp(minWidthDp);
        ghostPaint.setColor(GHOST_COLOR);
    }

    /** Shows or hides the ghost; true if that changed anything (then the width did). */
    boolean setGhost(boolean value) {
        if (ghost == value) {
            return false;
        }
        ghost = value;
        invalidateSelf();
        return true;
    }

    boolean hasGhost() {
        return ghost;
    }

    private float ghostLeft() {
        return textWidth + AndroidUtilities.dpf2(GHOST_GAP_DP);
    }

    private float ghostSize() {
        return height * CAPS * GHOST_SIZE;
    }

    /** Whether {@code x}, from the wordmark's left, is on the ghost (with a margin for a finger). */
    boolean isOverGhost(float x) {
        return ghost && x >= ghostLeft() - AndroidUtilities.dpf2(GHOST_GAP_DP) && x <= ghostLeft() + ghostSize() + AndroidUtilities.dpf2(4); // the emoji status starts there
    }

    /** Whether the text is this wordmark (not "Connecting..." or another title). */
    static boolean isIn(CharSequence text, TGHubWordmark wordmark) {
        if (text instanceof Spanned) {
            for (ImageSpan span : ((Spanned) text).getSpans(0, text.length(), ImageSpan.class)) {
                if (span.getDrawable() == wordmark) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A ghost with a round head, three folds and two eyes cut out, in a 24 x 24 box. */
    private static Path ghostPath() {
        if (ghostPath == null) {
            final Path path = new Path();
            path.setFillType(Path.FillType.EVEN_ODD);
            path.moveTo(3.5f, 11f);
            path.cubicTo(3.5f, 6f, 7.2f, 2f, 12f, 2f);
            path.cubicTo(16.8f, 2f, 20.5f, 6f, 20.5f, 11f);
            path.lineTo(20.5f, 20.6f);
            path.cubicTo(20.5f, 21.7f, 19.3f, 22.3f, 18.4f, 21.6f);
            path.lineTo(16.2f, 19.9f);
            path.lineTo(13.1f, 22f);
            path.cubicTo(12.4f, 22.4f, 11.6f, 22.4f, 10.9f, 22f);
            path.lineTo(7.8f, 19.9f);
            path.lineTo(5.6f, 21.6f);
            path.cubicTo(4.7f, 22.3f, 3.5f, 21.7f, 3.5f, 20.6f);
            path.close();
            path.addOval(7.4f, 8.8f, 10.4f, 12.8f, Path.Direction.CW);
            path.addOval(13.6f, 8.8f, 16.6f, 12.8f, Path.Direction.CW);
            ghostPath = path;
        }
        return ghostPath;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final Rect b = getBounds();
        final float scale = b.height() > 0 ? Math.min(1f, b.height() / (float) height) : 1f;
        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(scale, scale);
        canvas.drawText(TEXT, 0, height * CAPS, paint);
        if (ghost) {
            // Centered on the capitals.
            final float size = ghostSize();
            canvas.translate(ghostLeft(), (height * CAPS - size) / 2f);
            canvas.scale(size / GHOST_BOX, size / GHOST_BOX);
            canvas.drawPath(ghostPath(), ghostPaint);
        }
        canvas.restore();
    }

    @Override
    public int getIntrinsicWidth() {
        return Math.max(minWidth, ghost ? (int) Math.ceil(ghostLeft() + ghostSize()) : textWidth);
    }

    @Override
    public int getIntrinsicHeight() {
        return height;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        ghostPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
