package org.telegram.tghub;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Cells.ChatMessageCell;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * "Полупрозрачные удалённые" for what the chat's list draws outside of a cell: an album's bubble, names, caption, time
 * and reactions (a cell draws only its photo), and the gradient bubble of an outgoing message. A wholly deleted album
 * is drawn in one half transparent layer, as a single message is; the cells in it do not dim themselves then ({@link
 * ChatMessageCell#tghubInLayer}). Of an album deleted in part only the deleted photos and files are dimmed, each by
 * itself, and the bubble, the caption and the time stay as they are, as in TGHub for Windows.
 *
 * <p>One for a list. The list tells it the backgrounds instead of drawing them, and with the first cell of an album all
 * its cells are drawn, with what goes over them.
 */
public final class TGHubTranslucent {

    /** The strength of a deleted message, of 255. */
    public static final int ALPHA = 128;

    /** The list's own {@code drawChild}. */
    public interface DrawChild {
        boolean draw(Canvas canvas, View child, long drawingTime);
    }

    private static final class Background {
        ChatMessageCell cell;
        /** Of the album's bubble; without {@code album} the cell draws its own. */
        boolean album, top, bottom, selected;
        int l, t, r, b;
        float scaleX, scaleY;
    }

    private final ViewGroup list;
    private final DrawChild drawChild;
    private final Utilities.Callback<Canvas> drawAfter;
    private final ArrayList<ChatMessageCell>[] after;

    /** By album, or by cell for a message without one: what was not drawn yet in this frame. */
    private final IdentityHashMap<Object, ArrayList<Background>> left = new IdentityHashMap<>();
    private boolean drawing;

    /** @param after the cells whose parts {@code drawAfter} draws over the others; it empties them. */
    @SafeVarargs
    public TGHubTranslucent(ViewGroup list, DrawChild drawChild, Utilities.Callback<Canvas> drawAfter, ArrayList<ChatMessageCell>... after) {
        this.list = list;
        this.drawChild = drawChild;
        this.drawAfter = drawAfter;
        this.after = after;
    }

    private static Object keyOf(ChatMessageCell cell) {
        final MessageObject.GroupedMessages group = cell.getCurrentMessagesGroup();
        return group != null ? group : cell;
    }

    /** Before the backgrounds: which cells are drawn in a layer. */
    public void prepare() {
        left.clear();
        final IdentityHashMap<Object, Boolean> whole = new IdentityHashMap<>();
        for (int i = 0, count = list.getChildCount(); i < count; i++) {
            if (list.getChildAt(i) instanceof ChatMessageCell) {
                final ChatMessageCell cell = (ChatMessageCell) list.getChildAt(i);
                final Object key = keyOf(cell);
                if (!TGHubHistory.drawsTranslucent(cell.getMessageObject())) {
                    whole.put(key, false);
                } else if (!whole.containsKey(key)) {
                    whole.put(key, key == cell ? cell.drawBackgroundInParent() || cell.getTransitionParams().animateBackgroundBoundsInner
                        : allTranslucent(((MessageObject.GroupedMessages) key).messages));
                }
            }
        }
        for (int i = 0, count = list.getChildCount(); i < count; i++) {
            if (list.getChildAt(i) instanceof ChatMessageCell) {
                final ChatMessageCell cell = (ChatMessageCell) list.getChildAt(i);
                final Object key = keyOf(cell);
                final boolean inLayer = whole.get(key);
                if (inLayer) {
                    left.put(key, new ArrayList<>());
                }
                if (cell.tghubInLayer != inLayer) {
                    cell.tghubInLayer = inLayer;
                    cell.invalidate(); // what is recorded of it was dimmed, or was not
                }
            }
        }
    }

    /** Also of those out of the screen; those that leave the chat now are not in it any more. */
    static boolean allTranslucent(List<MessageObject> messages) {
        for (int i = 0; i < messages.size(); i++) {
            if (!TGHubHistory.drawsTranslucent(messages.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** An album's bubble. Whether it is drawn later, in the layer. */
    public boolean holdBackground(MessageObject.GroupedMessages group, int l, int t, int r, int b, boolean selected) {
        final ArrayList<Background> backgrounds = left.get(group);
        if (backgrounds == null) {
            return false;
        }
        final Background background = new Background();
        background.cell = group.transitionParams.cell;
        background.album = true;
        background.top = group.transitionParams.pinnedTop;
        background.bottom = group.transitionParams.pinnedBotton;
        background.selected = selected;
        background.l = l;
        background.t = t;
        background.r = r;
        background.b = b;
        background.scaleX = background.cell.getScaleX();
        background.scaleY = background.cell.getScaleY();
        backgrounds.add(background);
        return true;
    }

    /** The bubble of a single message that the list draws. Whether it is drawn later, in the layer. */
    public boolean holdBackground(ChatMessageCell cell) {
        final ArrayList<Background> backgrounds = left.get(cell);
        if (backgrounds == null) {
            return false;
        }
        final Background background = new Background();
        background.cell = cell;
        backgrounds.add(background);
        return true;
    }

    /** Whether the list draws cells into a layer now: only what belongs in it. */
    public boolean isDrawing() {
        return drawing;
    }

    /** At the start of the list's {@code drawChild}. Whether the cell is drawn already, with its album. */
    public boolean draw(Canvas canvas, View child, long drawingTime) {
        if (drawing || !(child instanceof ChatMessageCell) || !((ChatMessageCell) child).tghubInLayer) {
            return false;
        }
        final Object key = keyOf((ChatMessageCell) child);
        final ArrayList<Background> backgrounds = left.remove(key);
        if (backgrounds != null) {
            drawLayer(canvas, key, backgrounds, drawingTime);
        }
        return true;
    }

    private void drawLayer(Canvas canvas, Object key, ArrayList<Background> backgrounds, long drawingTime) {
        final ArrayList<View> cells = new ArrayList<>();
        float top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        for (int i = 0, count = list.getChildCount(); i < count; i++) {
            final View view = list.getChildAt(i);
            if (view instanceof ChatMessageCell && ((ChatMessageCell) view).tghubInLayer && keyOf((ChatMessageCell) view) == key && view.getVisibility() == View.VISIBLE) {
                cells.add(view);
                top = Math.min(top, view.getY());
                bottom = Math.max(bottom, view.getY() + view.getHeight());
            }
        }
        for (Background background : backgrounds) {
            if (background.album) {
                top = Math.min(top, background.t);
                bottom = Math.max(bottom, background.b);
            }
        }
        if (top > bottom) {
            return;
        }
        // the list's own queue waits: what is drawn over the album goes into its layer
        final ArrayList<ArrayList<ChatMessageCell>> waiting = new ArrayList<>();
        for (ArrayList<ChatMessageCell> cellsAfter : after) {
            waiting.add(new ArrayList<>(cellsAfter));
            cellsAfter.clear();
        }
        final int around = AndroidUtilities.dp(24);
        final int save = canvas.saveLayerAlpha(0, top - around, list.getWidth(), bottom + around, ALPHA, Canvas.ALL_SAVE_FLAG);
        drawing = true;
        try {
            for (Background background : backgrounds) {
                draw(canvas, background);
            }
            for (View cell : cells) {
                drawChild.draw(canvas, cell, drawingTime);
            }
            drawAfter.run(canvas);
        } finally {
            drawing = false;
            canvas.restoreToCount(save);
            for (int i = 0; i < after.length; i++) {
                after[i].clear();
                after[i].addAll(waiting.get(i));
            }
        }
    }

    private static void draw(Canvas canvas, Background background) {
        final ChatMessageCell cell = background.cell;
        canvas.save();
        if (background.album) {
            if (background.scaleX != 1f || background.scaleY != 1f) {
                canvas.scale(background.scaleX, background.scaleY, background.l + (background.r - background.l) / 2f, background.t + (background.b - background.t) / 2f);
            }
            cell.drawBackground(canvas, background.l, background.t, background.r, background.b, background.top, background.bottom, background.selected, 0);
        } else {
            canvas.translate(cell.getX(), cell.getY() + cell.getPaddingTop());
            if (cell.getScaleX() != 1f) {
                canvas.scale(cell.getScaleX(), cell.getScaleY(), cell.getPivotX(), cell.getHeight() >> 1);
            }
            cell.drawBackgroundInternal(canvas, true);
        }
        canvas.restore();
    }

    // --- where a message is drawn apart from its list ---

    /** The message's menu is open, or its picture is made: a layer for a cell that relies on one, else 0. */
    public static int begin(Canvas canvas, View view) {
        return view instanceof ChatMessageCell && ((ChatMessageCell) view).tghubInLayer ? canvas.saveLayerAlpha(null, ALPHA, Canvas.ALL_SAVE_FLAG) : 0;
    }

    public static void end(Canvas canvas, int layer) {
        if (layer != 0) {
            canvas.restoreToCount(layer);
        }
    }

    /**
     * The picture of messages that fall to dust, drawn at full strength where cells rely on a layer: there it is dimmed
     * afterwards, an album once.
     */
    public static void dim(Canvas picture, List<View> views, float x, float y) {
        final IdentityHashMap<Object, RectF> places = new IdentityHashMap<>();
        for (View view : views) {
            if (view instanceof ChatMessageCell && ((ChatMessageCell) view).tghubInLayer) {
                final Object key = keyOf((ChatMessageCell) view);
                final RectF place = new RectF(view.getX() - x, view.getY() - y, view.getX() - x + view.getWidth(), view.getY() - y + view.getHeight());
                if (places.containsKey(key)) {
                    places.get(key).union(place);
                } else {
                    places.put(key, place);
                }
            }
        }
        if (!places.isEmpty()) {
            final Paint paint = new Paint();
            paint.setAlpha(ALPHA);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            for (RectF place : places.values()) {
                picture.drawRect(place, paint);
            }
        }
    }

    /** The caption of the last file of an album deleted in part, which the list draws: with its file, as the others' are. */
    public static float captionAlpha(ChatMessageCell cell) {
        final MessageObject.GroupedMessages group = cell.getCurrentMessagesGroup();
        final MessageObject.GroupedMessagePosition position = cell.getCurrentPosition();
        return group != null && group.isDocuments && position != null && (position.flags & MessageObject.POSITION_FLAG_BOTTOM) != 0
            && !cell.tghubInLayer && TGHubHistory.drawsTranslucent(cell.getMessageObject()) ? ALPHA / 255f : 1f;
    }
}
