package org.telegram.tghub;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

/** "Внешний вид ▸ Сообщения": the bubble's tail, the side button, the forward count, the online dot. */
public final class TGHubBubbles {

    private TGHubBubbles() {
    }

    // --- the tail ---

    public static boolean noTails() {
        return TGHubInterface.is(TGHubInterface.Option.NO_TAILS);
    }

    /** Marks a cached bubble picture as one without the tail: the cache compares radii. */
    public static int cacheRadius(int radius) {
        return noTails() ? radius + 10_000 : radius;
    }

    /**
     * Hooks in {@code MessageDrawable.generatePath}: the corner in the tail's place, round as the others. The body
     * keeps its side, 8 dp from the edge, so the bubble neither moves nor changes its width.
     */
    public static void startWithoutTail(Path path, Rect bounds, boolean out, int padding, int radius) {
        path.moveTo(out ? bounds.right - dp(8) - radius : bounds.left + dp(8) + radius, bounds.bottom - padding);
    }

    public static void finishWithoutTail(Path path, RectF rect, Rect bounds, boolean out, int padding, int radius) {
        final int bottom = bounds.bottom - padding;
        if (out) {
            final int right = bounds.right - dp(8);
            path.lineTo(right, bottom - radius);
            rect.set(right - radius * 2, bottom - radius * 2, right, bottom);
            path.arcTo(rect, 0, 90, false);
        } else {
            final int left = bounds.left + dp(8);
            path.lineTo(left, bottom - radius);
            rect.set(left, bottom - radius * 2, left + radius * 2, bottom);
            path.arcTo(rect, 180, -90, false);
        }
    }

    // --- the side button ---

    /** Hook in {@code ChatMessageCell}: 1 is "Share"; the original, the comments and an ad's buttons are other numbers. */
    public static int sideButton(int official) {
        return official == 1 && TGHubInterface.is(TGHubInterface.Option.HIDE_SHARE_BUTTON) ? 0 : official;
    }

    // --- the forward count ---

    /** Hooks in {@code ChatMessageCell}: the number to show left of the views, 0 for none. */
    public static int forwards(MessageObject message) {
        if (message == null || message.messageOwner == null || message.messageOwner.forwards <= 0 || message.isSponsored()) {
            return 0;
        }
        return TGHubInterface.is(TGHubInterface.Option.FORWARD_COUNT) ? message.messageOwner.forwards : 0;
    }

    /** The arrow with the number, or null. */
    public static CharSequence forwardsText(int forwards) {
        if (forwards <= 0) {
            return null;
        }
        final SpannableStringBuilder text = new SpannableStringBuilder("f ");
        text.setSpan(new ForwardsIcon(), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text.append(LocaleController.formatShortNumber(forwards, null));
    }

    public static int forwardsWidth(CharSequence text, TextPaint paint) {
        return (int) Math.ceil(Layout.getDesiredWidth(text, paint));
    }

    /** The arrow, as large and of the same color as the time's text. */
    private static final class ForwardsIcon extends ReplacementSpan {

        private final Drawable drawable = ContextCompat.getDrawable(ApplicationLoader.applicationContext, R.drawable.mini_forwarded).mutate();
        private int color;

        private static int size(Paint paint) {
            return (int) Math.ceil(paint.getTextSize());
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt metrics) {
            return size(paint);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {
            final int side = size(paint);
            if (color != paint.getColor()) {
                color = paint.getColor();
                drawable.setColorFilter(new android.graphics.PorterDuffColorFilter(color | 0xFF000000, android.graphics.PorterDuff.Mode.SRC_IN));
            }
            final Paint.FontMetrics metrics = paint.getFontMetrics();
            final int center = Math.round(y + (metrics.ascent + metrics.descent) / 2f);
            drawable.setAlpha(paint.getAlpha());
            drawable.setBounds((int) x, center - side / 2, (int) x + side, center - side / 2 + side);
            drawable.draw(canvas);
        }
    }

    // --- the online dot ---

    /** The sender's known status only: nothing is requested, and who hid the time has no dot. */
    private static boolean isOnline(int account, TLRPC.User user) {
        if (user == null || user.bot || UserObject.isUserSelf(user) || UserObject.isDeleted(user) || MessagesController.isSupportUser(user) || user.status == null) {
            return false;
        }
        if (user.status.expires <= 0) {
            return MessagesController.getInstance(account).onlinePrivacy.containsKey(user.id);
        }
        return user.status.expires > ConnectionsManager.getInstance(account).getCurrentTime();
    }

    /** Hook after the avatar's drawing, in the chat's list and in the cell. */
    public static void drawOnlineDot(Canvas canvas, View view, ImageReceiver avatar, MessageObject message, Theme.ResourcesProvider resourcesProvider) {
        if (message == null || avatar == null || message.isSponsored() || message.getDialogId() >= 0 || !TGHubInterface.is(TGHubInterface.Option.ONLINE_DOT)) {
            return;
        }
        final long sender = message.getFromChatId();
        if (sender <= 0 || message.forceAvatar || message.customAvatarDrawable != null) {
            return;
        }
        if (ChatObject.isChannelAndNotMegaGroup(MessagesController.getInstance(message.currentAccount).getChat(-message.getDialogId()))) {
            return; // a channel whose posts are signed by their authors
        }
        // Statuses arrive in the shared user object.
        if (!isOnline(message.currentAccount, MessagesController.getInstance(message.currentAccount).getUser(sender))) {
            return;
        }
        final float scale = avatar.getImageWidth() / dpf2(42);
        final float x = avatar.getImageX2() - dpf2(6) * scale;
        final float y = avatar.getImageY2() - dpf2(6) * scale;
        final Paint paint = Theme.dialogs_onlineCirclePaint;
        final float alpha = avatar.getAlpha();
        paint.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), alpha));
        canvas.drawCircle(x, y, dpf2(6.5f) * scale, paint);
        paint.setColor(Theme.multAlpha(Theme.getColor(Theme.key_chats_onlineCircle, resourcesProvider), alpha));
        canvas.drawCircle(x, y, dpf2(4.66f) * scale, paint);
    }
}
