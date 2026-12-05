package com.proxyplatform.app;

interface IExternalShizukuBridge {
    String state();
    void requestPermission();
    String compatibility();
    String status();
    String start(boolean logging, String vpnMode, String usbTethering);
    String stop();
    String installApex(String path);
    String dumpsysTethering();
    String clearSessionLog();
    // The main process receives the external manager Binder and relays it here.
    void attachShizukuBinder(IBinder binder);
}
