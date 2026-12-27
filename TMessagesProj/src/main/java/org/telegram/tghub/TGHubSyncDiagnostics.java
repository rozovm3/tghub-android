package org.telegram.tghub;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.tghub.sync.Output;
import org.telegram.tghub.sync.Progress;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.TreeSet;

/**
 * "Скопировать диагностику" (spec docs/spec/sync-clients.md, "Состояние и диагностика"). The copy is put together from
 * {@link Facts}, which has room only for numbers, switches and three versions: an address, a key, a name, an ID or a text
 * has no field here. Nothing is taken from a log, and nothing is sent anywhere.
 */
final class TGHubSyncDiagnostics {

    private TGHubSyncDiagnostics() {
    }

    /** Everything the copy may contain. A new field must not be able to hold anything of a person or a server. */
    static final class Facts {
        /** Versions; anything that does not look like one is left out of the copy. */
        String app, core, system;
        int status;
        /** Why it has stopped ({@code Output.Event.STOP_...}), or -1. */
        int stop = -1;
        /** Seconds; 0: never. */
        int now, syncedAt;
        long records;
        /** Files; -1: not counted yet. */
        int upload = -1, download = -1;
        /** Bytes; -1: not known. */
        long media = -1, text = -1, used = -1, limit = -1;
        int devices;
        boolean uploads, loads, wifi;
        Progress.Failure error;
        /** Numbers of the engine's warnings that are shown. */
        final TreeSet<Integer> warnings = new TreeSet<>();

        void warnings(Collection<Output.Event> shown) {
            for (Output.Event event : shown) {
                if (event.kind == Output.Event.WARNING) {
                    warnings.add(event.reason);
                }
            }
        }
    }

    private static final String[] WARNINGS = {"Server", "Restored", "Moved", "NoRoom", "Denied", "InviteGone", "Withheld", "Silent", "NotUnderstood", "NotRemoved",
        "NoSnapshot", "Clock", "Unreadable", "StillCounts", "Contradicts", "LeftOut", "Unsent", "NotConnected", "AlsoRemoved", "NothingSince"};
    private static final String[] STOPS = {"Left", "Removed", "Fork", "LogFork", "Rollback", "LogLost", "", "Damaged"};
    private static final String[] DETAILS = {"", "name", "timeout", "refused", "unreachable", "interrupted", "proxy", "handshake", "certificate", "malformed answer",
        "file not read", "file not written", "no space on the device", "file is another one", "another server or version", "invitation"};

    static String text(Facts facts) {
        final ArrayList<String> lines = new ArrayList<>();
        lines.add("TGHub Sync");
        line(lines, TGHubStrings.diagnosticsApp(), version(facts.app));
        line(lines, TGHubStrings.diagnosticsCore(), version(facts.core));
        line(lines, TGHubStrings.diagnosticsSystem(), version(facts.system));
        line(lines, TGHubStrings.diagnosticsNow(), utc(facts.now));
        line(lines, TGHubStrings.syncStatus(), TGHubSyncActivity.statusText(facts.status) + (facts.stop < 0 ? "" : " (" + name(STOPS, facts.stop) + ")"));
        line(lines, TGHubStrings.syncLast(), facts.syncedAt == 0 ? TGHubStrings.syncNever() : utc(facts.syncedAt));
        line(lines, TGHubStrings.diagnosticsUpload(), TGHubStrings.syncRecordsAndFiles(facts.records, Math.max(0, facts.upload)));
        line(lines, TGHubStrings.diagnosticsDownload(), facts.download < 0 ? null : TGHubStrings.syncFiles(facts.download));
        line(lines, TGHubStrings.diagnosticsMedia(), size(facts.media));
        line(lines, TGHubStrings.diagnosticsTexts(), size(facts.text));
        line(lines, TGHubStrings.syncUsed(), facts.used < 0 ? null : TGHubStrings.syncUsedOf(size(facts.used), size(facts.limit)));
        line(lines, TGHubStrings.syncDevices(), Integer.toString(facts.devices));
        line(lines, TGHubStrings.syncUploadMedia(), TGHubStrings.onOff(facts.uploads));
        line(lines, TGHubStrings.syncLoadByItself(), TGHubStrings.onOff(facts.loads));
        line(lines, TGHubStrings.syncWifiOnly(), TGHubStrings.onOff(facts.wifi));
        line(lines, TGHubStrings.diagnosticsError(), facts.error == null ? TGHubStrings.syncNoError()
            : TGHubStrings.syncError(facts.error.kind) + detail(facts.error.detail) + ", " + utc(facts.error.time));
        if (!facts.warnings.isEmpty()) {
            final List<String> names = new ArrayList<>();
            for (int warning : facts.warnings) {
                names.add(name(WARNINGS, warning));
            }
            line(lines, TGHubStrings.diagnosticsWarnings(), String.join(", ", names));
        }
        return String.join("\n", lines);
    }

    private static void line(List<String> lines, String name, String value) {
        if (value != null) {
            lines.add(name + ": " + value);
        }
    }

    /** Null if it is not one: at most three short numbers, so neither an address nor an ID. */
    static String version(String value) {
        return value != null && value.matches("(Android )?[0-9]{1,4}(\\.[0-9]{1,4}){0,2}(-[a-z0-9]{1,12})?") ? value : null;
    }

    private static String size(long bytes) {
        return bytes < 0 ? null : AndroidUtilities.formatFileSize(bytes);
    }

    private static String detail(int detail) {
        final String text = detail >= Progress.ENGINE ? "code " + (detail - Progress.ENGINE) : detail >= 100 ? "HTTP " + detail : name(DETAILS, detail);
        return text.isEmpty() ? "" : " (" + text + ")";
    }

    private static String name(String[] names, int number) {
        return number >= 0 && number < names.length ? names[number] : Integer.toString(number);
    }

    /** The user's time zone says where they are. */
    private static String utc(int time) {
        final SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(time * 1000L)) + " UTC";
    }
}
