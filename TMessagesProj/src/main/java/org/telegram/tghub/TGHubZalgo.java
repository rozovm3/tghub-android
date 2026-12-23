package org.telegram.tghub;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;

import org.telegram.messenger.MessageObject;

/**
 * The "zalgo" filter: at most two combining marks in a row, as the official code allows in names. Only what is drawn
 * changes. In a laid out text a surplus mark is not cut but replaced by an invisible one of the same length, so every
 * position (links, mentions, formatting, selection, quotes, search) stays that of the original text.
 */
public final class TGHubZalgo {

    private static final int ALLOWED = 2;
    /** Combining grapheme joiner: a mark of no width and no glyph. */
    private static final char INVISIBLE = '\u034F';

    private TGHubZalgo() {
    }

    private static boolean isOn() {
        return TGHubInterface.is(TGHubInterface.Option.ZALGO_FILTER);
    }

    private static boolean isMark(char c) {
        return c >= '\u0300' && (c <= '\u036F'
            || c >= '\u1AB0' && c <= '\u1AFF'
            || c >= '\u1DC0' && c <= '\u1DFF'
            || c >= '\u20D0' && c <= '\u20FF'
            || c >= '\uFE20' && c <= '\uFE2F');
    }

    /** Lies on a text the filter leaves alone; pieces cut from the text keep it. */
    private static final class Untouched {
    }

    /** Hooks where a message's text and caption are laid out: a sponsored message is drawn as it came. */
    public static CharSequence source(MessageObject message, CharSequence text) {
        if (message == null || text == null || !message.isSponsored() || !isOn() || firstSurplus(text) < 0) {
            return text;
        }
        final SpannableString spannable = new SpannableString(text);
        spannable.setSpan(new Untouched(), 0, spannable.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return spannable;
    }

    /** The index of the first surplus mark, or -1. */
    private static int firstSurplus(CharSequence text) {
        int run = 0;
        for (int i = 0, length = text.length(); i < length; i++) {
            if (!isMark(text.charAt(i))) {
                run = 0;
            } else if (++run > ALLOWED) {
                return i;
            }
        }
        return -1;
    }

    /** The text to lay out: of the same length, with the same spans. The same object when there is nothing to hide. */
    public static CharSequence forLayout(CharSequence text) {
        if (text == null || text.length() <= ALLOWED || !isOn()) {
            return text;
        }
        final int first = firstSurplus(text);
        if (first < 0 || text instanceof Spanned && ((Spanned) text).getSpans(0, text.length(), Untouched.class).length > 0) {
            return text;
        }
        final char[] chars = new char[text.length()];
        TextUtils.getChars(text, 0, chars.length, chars, 0);
        int run = ALLOWED;
        for (int i = first; i < chars.length; i++) {
            if (!isMark(chars[i])) {
                run = 0;
            } else if (++run > ALLOWED) {
                chars[i] = INVISIBLE;
            }
        }
        final String result = new String(chars);
        if (!(text instanceof Spanned)) {
            return result;
        }
        final SpannableString spannable = new SpannableString(result);
        TextUtils.copySpansFrom((Spanned) text, 0, chars.length, Object.class, spannable, 0);
        return spannable;
    }

    /** Hook in {@code AndroidUtilities.removeDiacritics} and the notifications: a plain text without the surplus marks. */
    public static String strip(String text) {
        if (text == null || text.length() <= ALLOWED || !isOn()) {
            return text;
        }
        final int first = firstSurplus(text);
        if (first < 0) {
            return text;
        }
        final StringBuilder result = new StringBuilder(text.length()).append(text, 0, first);
        int run = ALLOWED;
        for (int i = first; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (!isMark(c)) {
                run = 0;
            } else if (++run > ALLOWED) {
                continue;
            }
            result.append(c);
        }
        return result.toString();
    }
}
