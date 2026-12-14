package org.telegram.tghub;

/**
 * TGHub: no Telegram logo in what the app makes (CLAUDE.md, API terms §2.4). Compile-time constants: javac leaves
 * the guarded upstream code out.
 */
public final class TGHubBranding {

    /**
     * Telegram burns its animated plane and "TELEGRAM" into round video messages. TGHub burns in nothing at all:
     * the video the other side gets is the camera's (no watermark of our own either).
     */
    public static final boolean ROUND_VIDEO_WATERMARK = false;

    private TGHubBranding() {
    }
}
