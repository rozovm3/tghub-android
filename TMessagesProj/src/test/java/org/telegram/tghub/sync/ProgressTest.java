package org.telegram.tghub.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** "Последняя синхронизация" and "Последняя ошибка" (spec docs/spec/sync-clients.md, "Состояние и диагностика"). */
public class ProgressTest {

    private static final int PLAIN = 60, LISTENS = 110, LARGE = 300;

    private final Progress progress = new Progress();

    private void answer(long timeout, boolean synced, long queued, int now) {
        progress.answered(timeout, true, now);
        if (synced) {
            progress.synced();
        }
        progress.saved(queued, now);
    }

    private String error(int now) {
        final Progress.Failure last = progress.last(now);
        return last == null ? null : last.kind + "/" + last.detail + "@" + last.time;
    }

    @Test
    public void whenEverythingIsReadAndSent() {
        answer(PLAIN, false, 0, 100);
        assertEquals("a greeting says nothing", 0, progress.syncedAt());
        answer(PLAIN, true, 0, 101);
        assertEquals(101, progress.syncedAt());
        progress.saved(0, 150);
        assertEquals("no answer, only a change here", 101, progress.syncedAt());
        answer(LISTENS, false, 0, 160);
        assertEquals("nothing new", 160, progress.syncedAt());
    }

    @Test
    public void whatWaitsIsNotSynced() {
        answer(PLAIN, true, 3, 100);
        assertEquals(0, progress.syncedAt());
        answer(LARGE, false, 1, 110);
        assertEquals(0, progress.syncedAt());
        answer(LARGE, false, 0, 120);
        assertEquals("the last record is taken", 120, progress.syncedAt());
        answer(LARGE, false, 0, 130);
        assertEquals("a part of a file does not count", 120, progress.syncedAt());
    }

    @Test
    public void afterAnInterruptionThereMayBeMore() {
        answer(PLAIN, true, 0, 100);
        progress.failed(LISTENS, Progress.NO_ANSWER, Progress.TIMEOUT, 200);
        progress.saved(0, 200);
        assertEquals("an attempt is not a sync", 100, progress.syncedAt());
        answer(PLAIN, false, 0, 210);
        assertEquals("a greeting", 100, progress.syncedAt());
        answer(LISTENS, false, 0, 260);
        assertEquals(260, progress.syncedAt());
        progress.asksAnew();
        answer(PLAIN, false, 0, 300);
        assertEquals("not all has come yet", 260, progress.syncedAt());
        answer(PLAIN, true, 0, 301);
        assertEquals(301, progress.syncedAt());
    }

    @Test
    public void anAnswerIsNotAlwaysAll() {
        answer(PLAIN, true, 0, 100);
        progress.answered(LISTENS, false, 200);
        progress.saved(0, 200);
        assertEquals("the server cannot answer, or there is more", 100, progress.syncedAt());
        answer(PLAIN, false, 0, 210);
        assertEquals("not known until news are answered", 100, progress.syncedAt());
        answer(LISTENS, false, 0, 260);
        assertEquals(260, progress.syncedAt());
    }

    @Test
    public void largeCallsHaveTheirOwnInterruption() {
        progress.failed(LARGE, Progress.NO_ANSWER, 500, 200);
        answer(LISTENS, false, 0, 230);
        progress.failed(LARGE, Progress.NO_ANSWER, 500, 259);
        answer(LISTENS, false, 0, 259);
        assertNull(error(259));
        progress.failed(LARGE, Progress.NO_ANSWER, 500, 260);
        answer(LISTENS, false, 0, 261);
        assertEquals("2/500@260", error(261));
        answer(LARGE, false, 0, 270);
        progress.failed(LARGE, Progress.NO_ANSWER, 500, 330);
        answer(LISTENS, false, 0, 331);
        assertEquals("they went on meanwhile", "2/500@260", error(331));
    }

    @Test
    public void aShortInterruptionIsNoError() {
        answer(PLAIN, true, 0, 100);
        progress.failed(LISTENS, Progress.NO_NETWORK, Progress.NAME, 200);
        assertNull(error(230));
        progress.failed(LISTENS, Progress.NO_NETWORK, Progress.NAME, 240);
        assertNull(error(259));
        answer(PLAIN, false, 0, 259);
        assertNull(error(9999));
    }

    @Test
    public void aLongOneIs() {
        progress.failed(LISTENS, Progress.NO_NETWORK, Progress.NAME, 200);
        assertEquals("it lasts", "1/1@200", error(260));
        progress.failed(LISTENS, Progress.NO_ANSWER, Progress.TIMEOUT, 300);
        assertEquals("the latest attempt", "2/2@300", error(300));
        answer(PLAIN, true, 0, 400);
        assertEquals("a sync does not erase it", "2/2@300", error(500));
        assertEquals("and is later", 400, progress.syncedAt());
        progress.failed(LISTENS, Progress.REFUSED, Progress.CLOSED_PORT, 600);
        assertEquals("the former one until this has lasted", "2/2@300", error(630));
        answer(PLAIN, true, 0, 631);
        assertEquals("2/2@300", error(9999));
        progress.failed(LISTENS, Progress.REFUSED, Progress.CLOSED_PORT, 700);
        answer(PLAIN, true, 0, 800);
        assertEquals("over, but it had lasted", "3/3@700", error(800));
    }

    @Test
    public void whatTheServerRefusesIsNoSync() {
        answer(LISTENS, true, 0, 100);
        progress.answered(LISTENS, true, 200);
        progress.refused(Progress.NO_ROOM, Progress.ENGINE + 1, 200);
        progress.saved(0, 200);
        assertEquals(100, progress.syncedAt());
        assertEquals("5/1001@200", error(200));
        progress.error(Progress.FILE, Progress.FILE_READ, 210);
        assertEquals("at once", "6/10@210", error(210));
    }

    @Test
    public void afterARestart() {
        progress.restore(100, new Progress.Failure(Progress.FILE, Progress.FILE_WRITE, 90));
        assertEquals(100, progress.syncedAt());
        assertEquals("6/11@90", error(200));
        answer(PLAIN, false, 0, 200);
        assertEquals("nothing is known yet", 100, progress.syncedAt());
        answer(PLAIN, true, 0, 50);
        assertEquals("the clock was ahead", 50, progress.syncedAt());
        progress.restore(0, null);
        assertEquals(0, progress.syncedAt());
        assertNull(error(200));
    }
}
