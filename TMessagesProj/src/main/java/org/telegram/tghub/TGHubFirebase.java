package org.telegram.tghub;

/**
 * TGHub: of Firebase, only Cloud Messaging is in the app (push notifications through the owner's own
 * Firebase project, see tghub.gradle). Telegram's other Firebase libraries are compiled against only.
 */
public final class TGHubFirebase {

    /**
     * Firebase App Indexing (reports Google Assistant actions to Google) is not in the app. A compile-time
     * constant: javac leaves the guarded code out, so its classes are never needed.
     */
    public static final boolean APP_INDEXING = false;

    private TGHubFirebase() {
    }
}
