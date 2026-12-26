// TGHub: "Работать в фоне". When the connection to the server is looked after while tgnet sleeps, and how long a lost
// one is waited for. Only times: no sockets, no keys, nothing of MTProto. Network thread.

#ifndef KEEPCONNECTION_H
#define KEEPCONNECTION_H

#include <cstdint>

class KeepConnection {

public:
    // As tgnet's push connection: a ping every 3 minutes, and the server waits 7 for the next.
    static const int32_t PING_EVERY = 3 * 60000;
    static const int32_t DISCONNECT_DELAY = 7 * 60;

    // With a ping of the push connection the radio is awake already.
    bool isDue(int64_t now, bool withPush) const {
        return next == 0 || now >= next || (withPush && now - last >= 60000);
    }

    int32_t timeToPing(int64_t now) const {
        return next <= now ? 0 : (int32_t) (next - now);
    }

    void onTry(int64_t now) {
        last = now;
        next = now + PING_EVERY;
    }

    // No key yet: tgnet makes one meanwhile, or cannot.
    void onNoKey(int64_t now) {
        next = now + 4000 + reconnectPause();
    }

    void onPing(int64_t id) {
        pingId = id;
    }

    // The push connection counts pings with the same number: the last one is not always ours.
    bool isPong(int64_t id) {
        if (pingId == 0 || pingId != id) {
            return false;
        }
        pingId = 0;
        failures = 0;
        return true;
    }

    // The connection stands, but only an answer says that it is good.
    void onConnected() {
        next = 0;
    }

    // Another network, or the alarm: what has failed until now counts no more.
    void now() {
        next = 0;
        failures = 0;
    }

    // Not in use: the first ping comes at once when it is.
    void reset() {
        now();
        pingId = 0;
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
};

#endif
