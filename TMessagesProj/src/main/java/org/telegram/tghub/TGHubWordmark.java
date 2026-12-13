package org.telegram.tghub;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;

/**
 * TGHub: the app's name as a wordmark, where Telegram draws its "Telegram" wordmark (the chat list's title, the
 * intro's first page). White text, so the screens' MULTIPLY color filters tint it as they tinted Telegram's.
 */
public class TGHubWordmark extends Drawable {

    private static final String TEXT = "TGHub";
    // Telegram's wordmark: the capitals take ~77% of its height, the rest is the descender of its "g".
    private static final float CAPS = 0.77f;
    private static final float CAP_HEIGHT_OF_TEXT_SIZE = 0.711f; // Roboto

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int width, height;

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
        width = Math.max((int) Math.ceil(paint.measureText(TEXT)), AndroidUtilities.dp(minWidthDp));
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final Rect b = getBounds();
        final float scale = b.height() > 0 ? Math.min(1f, b.height() / (float) height) : 1f;
        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(scale, scale);
        canvas.drawText(TEXT, 0, height * CAPS, paint);
        canvas.restore();
    }

    @Override
    public int getIntrinsicWidth() {
        return width;
    }

    @Override
    public int getIntrinsicHeight() {
        return height;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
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
