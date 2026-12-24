package org.telegram.tghub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AccountOrderTest {

    /** User id and time of login: Telegram's order is 10, 20, 30, 40. */
    private final Map<Long, Long> logins = new HashMap<>();

    public AccountOrderTest() {
        for (long id = 10; id <= 40; id += 10) {
            logins.put(id, 1700000000L + id);
        }
    }

    private List<Long> sorted(List<Long> order) {
        final List<Long> all = new ArrayList<>(logins.keySet());
        Collections.sort(all, Collections.reverseOrder()); // whatever they come in
        Collections.sort(all, (a, b) -> AccountOrder.compare(order, a, logins.get(a), b, logins.get(b)));
        return all;
    }

    private static List<Long> list(long... ids) {
        final List<Long> list = new ArrayList<>();
        for (long id : ids) {
            list.add(id);
        }
        return list;
    }

    @Test
    public void withoutAListTelegramsOrder() {
        assertEquals(list(10, 20, 30, 40), sorted(list()));
    }

    @Test
    public void listedOnesFirstTheOthersByLogin() {
        assertEquals(list(30, 10, 20, 40), sorted(list(30, 10)));
        assertEquals("one that is gone does not matter", list(40, 10, 20, 30), sorted(list(99, 40)));
        logins.put(5L, 1800000000L);
        assertEquals("a new account is the last", list(40, 30, 20, 10, 5), sorted(list(40, 30, 20, 10)));
    }

    @Test
    public void everyOrderIsConsistent() {
        for (List<Long> order : Arrays.asList(list(), list(20), list(40, 20), list(30, 40, 10, 20))) {
            for (long a : logins.keySet()) {
                for (long b : logins.keySet()) {
                    final int there = AccountOrder.compare(order, a, logins.get(a), b, logins.get(b));
                    final int back = AccountOrder.compare(order, b, logins.get(b), a, logins.get(a));
                    assertEquals(Integer.signum(there), -Integer.signum(back));
                    assertEquals(a == b, there == 0);
                }
            }
        }
    }

    @Test
    public void currentAccountKeepsItsPlace() {
        // 20 is the current one: the settings show 10, 30, 40
        assertEquals(list(40, 20, 10, 30), AccountOrder.dragged(list(10, 20, 30, 40), list(40, 10, 30)));
        assertEquals("the first", list(10, 40, 30, 20), AccountOrder.dragged(list(10, 20, 30, 40), list(40, 30, 20)));
        assertEquals("the last", list(30, 10, 20, 40), AccountOrder.dragged(list(10, 20, 30, 40), list(30, 10, 20)));
        // then 40 becomes the current one: the others stand as before
        final List<Long> order = AccountOrder.dragged(list(10, 20, 30, 40), list(40, 10, 30));
        final List<Long> shown = sorted(order);
        shown.remove(40L);
        assertEquals(list(20, 10, 30), shown);
        assertEquals("nothing moved", order, AccountOrder.dragged(order, shown));
    }

    @Test
    public void accountsThatChangedMeanwhile() {
        assertEquals("one has logged out while it was shown", list(30, 20, 10), AccountOrder.dragged(list(10, 20, 30), list(30, 40, 10)));
        assertEquals("one has come and is not shown yet", list(30, 20, 10, 40), AccountOrder.dragged(list(10, 20, 30, 40), list(30, 10)));
    }

    @Test
    public void savedAndRead() {
        final List<Long> order = list(7000000001L, 10, 30);
        assertEquals(order, AccountOrder.read(AccountOrder.write(order)));
        assertTrue(AccountOrder.read(null).isEmpty());
        assertTrue(AccountOrder.read("").isEmpty());
        assertEquals(list(10, 30), AccountOrder.read("10,x,-5,, 30,10"));
    }
}
