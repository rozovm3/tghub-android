package org.telegram.tghub;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The user's own order of the accounts, by user id; without Android, for the tests. See {@link TGHubAccountOrder}. */
final class AccountOrder {

    private AccountOrder() {
    }

    /** Accounts of the list by their place in it, then the others as Telegram puts them: by the time of their login. */
    static int compare(List<Long> order, long firstId, long firstLogin, long secondId, long secondLogin) {
        final int first = order.indexOf(firstId), second = order.indexOf(secondId);
        if (first >= 0 && second >= 0) {
            return Integer.compare(first, second);
        }
        if (first >= 0 || second >= 0) {
            return first >= 0 ? -1 : 1;
        }
        return Long.compare(firstLogin, secondLogin);
    }

    /**
     * The new order after some of the accounts were dragged. {@code all}: every account in the order so far;
     * {@code shown}: those of the list on the screen as they stand there now. Whoever is not shown, like the current
     * account, keeps its place.
     */
    static List<Long> dragged(List<Long> all, List<Long> shown) {
        final Set<Long> places = new HashSet<>(shown);
        final List<Long> moved = new ArrayList<>(shown);
        moved.retainAll(new HashSet<>(all));
        final List<Long> result = new ArrayList<>(all.size());
        int next = 0;
        for (Long id : all) {
            result.add(places.contains(id) ? moved.get(next++) : id);
        }
        return result;
    }

    static String write(Collection<Long> order) {
        final StringBuilder text = new StringBuilder();
        for (Long id : order) {
            text.append(text.length() == 0 ? "" : ",").append(id.longValue());
        }
        return text.toString();
    }

    /** Whatever cannot be read is left out: such an account is put where Telegram puts it. */
    static List<Long> read(String text) {
        final List<Long> order = new ArrayList<>();
        if (text != null) {
            for (String part : text.split(",")) {
                try {
                    final long id = Long.parseLong(part.trim());
                    if (id > 0 && !order.contains(id)) {
                        order.add(id);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return order;
    }
}
