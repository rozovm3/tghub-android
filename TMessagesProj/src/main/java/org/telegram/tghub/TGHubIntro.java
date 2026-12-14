package org.telegram.tghub;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.GenericProvider;
import org.telegram.messenger.R;
import org.telegram.ui.Components.LayoutHelper;

/**
 * TGHub: the intro's first page without Telegram's logo and its animation. The intro's renderer gets transparent
 * textures for Telegram's circle and plane, so it draws nothing there, and a still TGHub icon stands in their place,
 * fading out as the pages scroll on (the other pages' pictures are Telegram's generic ones and stay).
 */
public final class TGHubIntro {

    private static final String ICON_TAG = "tghub_intro_icon";
    private static final int ICON_SIZE_DP = 120;

    /** A transparent texture. */
    public static final GenericProvider<Void, Bitmap> BLANK = v -> Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);

    private TGHubIntro() {
    }

    /** The still icon, over the renderer's view (in {@code parent}, centered as it is). */
    public static void addIcon(Context context, FrameLayout parent, int page) {
        ImageView icon = new ImageView(context);
        icon.setTag(ICON_TAG);
        icon.setImageResource(R.drawable.ic_launcher_dr);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(icon, LayoutHelper.createFrame(ICON_SIZE_DP, ICON_SIZE_DP, Gravity.CENTER));
        setVisible(icon, page == 0 ? 1f : 0f);
    }

    /**
     * The first page's text with a last line saying the app is an unofficial Telegram client (API terms 2.2: users
     * must know it runs on Telegram's API, prominently in the intro). One line, so it fits above the page dots.
     */
    public static String withUnofficialNote(String message) {
        return message + "\n**" + TGHubStrings.unofficialTelegramClient() + "**";
    }

    /** As the pager scrolls: shown on the first page, gone from the second. */
    public static void onScrolled(FrameLayout parent, int position, float positionOffset) {
        View icon = parent != null ? parent.findViewWithTag(ICON_TAG) : null;
        if (icon != null) {
            setVisible(icon, position == 0 ? 1f - positionOffset : 0f);
        }
    }

    private static void setVisible(View icon, float alpha) {
        icon.setAlpha(alpha);
        icon.setVisibility(alpha > 0 ? View.VISIBLE : View.INVISIBLE);
    }
}
