package dev.shizzi;

import android.os.ParcelFileDescriptor;

interface ITetherService {

    String start(boolean logging, String vpnMode, String usbTethering) = 0;

    void setLogging(boolean enabled) = 1;

    String stop() = 2;

    String getStatus() = 3;

    String runProbes(boolean attemptTethering, int availabilityTimeoutMs) = 4;

    void clearLog() = 5;

    String checkCompatibility() = 6;

    String installTetheringApex(in ParcelFileDescriptor apex) = 7;

    String rebootDevice() = 8;

    int getContractVersion() = 9;

    // Reserved Shizuku lifecycle transaction; keep existing RPC numbers stable.
    void destroy() = 16777114;
}
