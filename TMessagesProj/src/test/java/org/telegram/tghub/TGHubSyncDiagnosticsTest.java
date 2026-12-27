package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.telegram.tghub.sync.Output;
import org.telegram.tghub.sync.Progress;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/** What can get into "Скопировать диагностику" at all: numbers, switches, and versions that look like versions. */
public class TGHubSyncDiagnosticsTest {

    @Test
    public void thereIsNoRoomForTexts() {
        for (Field field : TGHubSyncDiagnostics.Facts.class.getDeclaredFields()) {
            final Class<?> type = field.getType();
            if (field.isSynthetic()) {
                continue;
            }
            assertTrue(field.getName(), type == int.class || type == long.class || type == boolean.class || type == Progress.Failure.class
                || field.getName().equals("warnings") || Arrays.asList("app", "core", "system").contains(field.getName()));
        }
        for (Field field : Progress.Failure.class.getDeclaredFields()) {
            assertTrue(field.getName(), field.isSynthetic() || field.getType() == int.class || Modifier.isStatic(field.getModifiers()));
        }
    }

    @Test
    public void onlyVersionsAreVersions() {
        for (String good : new String[]{"13.4.6", "0.1.0", "Android 16", "Android 8.1.0", "1.2.3-beta1"}) {
            assertEquals(good, TGHubSyncDiagnostics.version(good));
        }
        for (String bad : new String[]{null, "", "sync.example.org", "example.org:8443", "203.0.113.7:8443", "203.0.113.7", "[2001:db8::1]", "https://example.org/x", "Maria Petrova", "@maria",
            "Maria", "13.4.6 Maria", "13.4.6\nexample.org", "00112233445566778899aabbccddeeff", "5000000042"}) {
            assertNull(bad, TGHubSyncDiagnostics.version(bad));
        }
    }

    @Test
    public void ofAWarningOnlyItsNumber() throws Exception {
        final TGHubSyncDiagnostics.Facts facts = new TGHubSyncDiagnostics.Facts();
        final byte[] moved = {(byte) 0x82, 0x18, 40, (byte) 0x82, 2, 0x63, 'a', '.', 'b'};
        facts.warnings(Arrays.asList(Output.Event.decode(moved), Output.Event.decode(moved)));
        assertEquals("[2]", facts.warnings.toString());
    }
}
