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
 * fading out as the pages scroll on (the other pages' pictures are Telegram's generic ones and stay). On the first
 * page the renderer's view is hidden altogether: it still draws the frame of Telegram's logo there (a ring, a glow).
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
        icon.setImageResource(R.drawable.tghub_intro_icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(icon, LayoutHelper.createFrame(ICON_SIZE_DP, ICON_SIZE_DP, Gravity.CENTER));
        setVisible(parent, page == 0 ? 1f : 0f);
    }

    /**
     * The first page's text, in place of Telegram's: an unofficial client working on Telegram's API (API terms 2.2:
     * users must know it, prominently in the intro). Set, never appended: the intro's views are made again (theme
     * switch) from the same texts.
     */
    public static String firstPageMessage() {
        return TGHubStrings.introFirstPage();
    }

    /** As the pager scrolls: shown on the first page, gone from the second. */
    public static void onScrolled(FrameLayout parent, int position, float positionOffset) {
        if (parent != null) {
            setVisible(parent, position == 0 ? 1f - positionOffset : 0f);
        }
    }

    /**
     * The icon at {@code alpha}, the renderer's view at the rest: on the first page only the icon shows (what the
     * renderer still draws there, the frame of Telegram's logo, is hidden), on the others only the renderer.
     */
    private static void setVisible(FrameLayout parent, float alpha) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            child.setAlpha(ICON_TAG.equals(child.getTag()) ? alpha : 1f - alpha);
        }
    }
}
