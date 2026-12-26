// TGHub: "Работать в фоне". When the connection to the server is looked after while tgnet sleeps, and how long a lost
// one is waited for. Only times: no sockets, no keys, nothing of MTProto. Network thread.

#ifndef KEEPCONNECTION_H
#define KEEPCONNECTION_H

#include <algorithm>
#include <cstdint>

class KeepConnection {

public:
    // As tgnet's push connection: a ping every 3 minutes, and the server waits 7 for the next.
    static const int32_t PING_EVERY = 3 * 60000;
    static const int32_t DISCONNECT_DELAY = 7 * 60;
    // A VPN, a proxy or a router may close a connection that is quiet, often after 2 minutes: then the pings come
    // sooner, but never more often than this.
    static const int32_t PING_LEAST = 45000;
    // A connection lost sooner after the last word was not closed for being quiet.
    static const int32_t QUIET = 30000;
    // How long it has to hold before a longer pause is tried, and the most this grows to when that fails.
    static const int32_t LONGER_AFTER = 30 * 60000, LONGER_AFTER_MOST = 8 * 60 * 60000, LONGER_BY = 30000;

    // With a ping of the push connection the radio is awake already.
    bool isDue(int64_t now, bool withPush) const {
        return next == 0 || now >= next || (withPush && now - last >= 60000);
    }

    int32_t timeToPing(int64_t now) const {
        return next <= now ? 0 : (int32_t) (next - now);
    }

    // The pause between pings that this network bears, as far as it is known.
    int32_t pingEvery() const {
        return every;
    }

    void onTry(int64_t now) {
        last = now;
        next = now + every;
    }

    // No key yet: tgnet makes one meanwhile, or cannot.
    void onNoKey(int64_t now) {
        next = now + 4000 + reconnectPause();
    }

    void onPing(int64_t id, int64_t now) {
        pingId = id;
        quietBefore = answered ? now - heard : 0;
    }

    // The push connection counts pings with the same number: the last one is not always ours.
    bool isPong(int64_t id, int64_t now) {
        if (pingId == 0 || pingId != id) {
            return false;
        }
        pingId = 0;
        failures = 0;
        if (!answered || holdsSince == 0) {
            holdsSince = now;
        } else if (every < PING_EVERY && now - holdsSince >= longerAfter) {
            holdsSince = now;
            before = every;
            every = std::min(every + LONGER_BY, PING_EVERY);
            next = last + every;
        }
        answered = true;
        heard = now;
        return true;
    }

    // Anything came through the connection: it is not quiet.
    void onData(int64_t now) {
        heard = now;
    }

    // The connection is gone. If it had worked and was quiet, that is why: closed by the other side after a time that is
    // known now, or a ping was sent into nothing, and then the time was shorter than the pause before it.
    // Closed by tgnet itself, it says nothing.
    void onLost(int64_t now, bool byItself) {
        bool worked = answered && !byItself;
        int64_t quiet = pingId != 0 ? quietBefore : now - heard;
        int64_t bears = pingId != 0 ? quiet / 2 : quiet / 4 * 3;
        answered = false;
        pingId = 0;
        holdsSince = 0;
        if (!worked || quiet < QUIET || quiet > every + QUIET) {
            return; // never worked, or was not quiet; or the phone slept past the ping: that says nothing of the network
        }
        if (before != 0) { // the longer pause was too long: back, and the next try later
            bears = std::max(bears, (int64_t) before);
            longerAfter = std::min(longerAfter * 2, LONGER_AFTER_MOST);
        }
        before = 0;
        every = (int32_t) std::max((int64_t) PING_LEAST, std::min(bears, (int64_t) every));
    }

    // The connection stands, but only an answer says that it is good.
    void onConnected() {
        next = 0;
    }

    // Something may have changed, or the alarm: what has failed until now counts no more.
    void now() {
        next = 0;
        failures = 0;
    }

    // Another kind of network: what was learned of the last one says nothing.
    void onNetwork(int32_t type) {
        if (type != network) {
            network = type;
            every = PING_EVERY;
            longerAfter = LONGER_AFTER;
            holdsSince = 0;
            before = 0;
            answered = false;
        }
        now();
    }

    // Not in use: the first ping comes at once when it is.
    void reset() {
        now();
        pingId = 0;
        answered = false;
        holdsSince = 0;
    }

    // From 1 second, as tgnet, to 2 minutes: a network without a way to Telegram does not empty the battery.
    int32_t reconnectPause() {
        int32_t pause = failures >= 7 ? 120000 : 1000 << failures;
        if (failures < 7) {
            failures++;
        }
        return pause;
    }

private:
    int64_t last = 0;
    int64_t next = 0;
    int64_t pingId = 0;
    int32_t failures = 0;

    int32_t every = PING_EVERY;
    int32_t before = 0; // the pause that held, while a longer one is tried
    int32_t longerAfter = LONGER_AFTER;
    int64_t holdsSince = 0;
    int64_t heard = 0;
    int64_t quietBefore = 0; // before the ping that has no answer yet
    bool answered = false; // this connection, at least once
    int32_t network = -1;
};

#endif
