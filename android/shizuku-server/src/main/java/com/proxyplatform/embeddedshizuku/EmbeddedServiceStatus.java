package com.proxyplatform.embeddedshizuku;

import android.content.pm.PackageManager;
import rikka.shizuku.Shizuku;

/** Shared by production readiness and device tests; never reads Wi-Fi/ADB flags. */
public final class EmbeddedServiceStatus {
    private EmbeddedServiceStatus() {}

    public static boolean isReady() {
        try {
            if (!Shizuku.pingBinder()) return false;
            int uid = Shizuku.getUid();
            return (uid == 0 || uid == 2000)
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException failure) {
            return false;
        }
    }
}
