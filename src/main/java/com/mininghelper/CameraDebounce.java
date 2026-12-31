package com.mininghelper;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;

/** Makes a double-firing perspective key count as one press. */
final class CameraDebounce {
    private static final long WINDOW_MS = 200;
    private static CameraType last;
    private static long changedAt;

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            CameraType now = mc.options.getCameraType();
            if (last != null && now != last) {
                long time = System.currentTimeMillis();
                if (time - changedAt < WINDOW_MS) {
                    now = last; // second press too soon: undo it
                } else {
                    now = last.cycle(); // one step, even if both presses landed in the same tick
                    changedAt = time;
                }
                mc.options.setCameraType(now);
            }
            last = now;
        });
    }
}
