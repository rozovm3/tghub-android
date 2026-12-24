package android.text;

/** In place of Android's stub, for tests on a computer. */
public class TextUtils {

    public static boolean isEmpty(CharSequence text) {
        return text == null || text.length() == 0;
    }

    public static boolean equals(CharSequence a, CharSequence b) {
        return a == b || a != null && b != null && a.toString().equals(b.toString());
    }

    public static String join(CharSequence delimiter, Iterable<?> tokens) {
        final StringBuilder result = new StringBuilder();
        for (Object token : tokens) {
            result.append(result.length() == 0 ? "" : delimiter).append(token);
        }
        return result.toString();
    }
}
