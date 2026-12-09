package com.proxyplatform.app;

/**
 * Closed set of customer-facing broadcast messages. Remote service details and
 * exceptions are deliberately not accepted as inputs or interpolated here.
 */
public final class BroadcastUiMessages {
    private BroadcastUiMessages() {}

    public static String operationResult(String state, boolean stopping) {
        if (stopping) {
            if ("READY".equals(state) || "IDLE".equals(state)) {
                return AppLanguageKt.tr("نجح إيقاف البث.", "Broadcast stopped successfully.");
            }
            return AppLanguageKt.tr("تعذر إيقاف البث. أعد المحاولة.", "Could not stop the broadcast. Try again.");
        }
        if ("ACTIVE".equals(state)) return AppLanguageKt.tr("نجح تشغيل البث.", "Broadcast started successfully.");
        if ("STARTING".equals(state)) return AppLanguageKt.tr("جارٍ تجهيز البث.", "Preparing the broadcast.");
        return AppLanguageKt.tr("تعذر تشغيل البث. تحقق من جاهزية الاتصال ثم أعد المحاولة.",
                "Could not start the broadcast. Check that the connection is ready, then try again.");
    }

    public static String failure(boolean serverReady, boolean adbReady) {
        if (!serverReady && !adbReady) {
            return AppLanguageKt.tr("خدمة البث غير متاحة. افتح صفحة ADB وأعد الاتصال ثم حاول مجدداً.",
                    "The broadcast service is unavailable. Open the ADB page, reconnect, and try again.");
        }
        return AppLanguageKt.tr("تعذر تنفيذ أمر البث. أعد المحاولة.",
                "Could not run the broadcast command. Try again.");
    }

    /** Whitelist codes, never interpolate remote exception messages or paths. */
    public static String startFailure(String code) {
        if ("MISSING_APIS".equals(code)) return AppLanguageKt.tr(
                "إصدار مكوّن مشاركة الشبكة في النظام لا يوفّر الواجهات المطلوبة للبث.",
                "The system tethering module does not provide the APIs required for sharing.");
        if ("TEST_NETWORK_FAILED".equals(code)) return AppLanguageKt.tr(
                "تعذر إنشاء شبكة البث داخل النظام. تأكد من صلاحيات خدمة ADB.",
                "Android could not create the sharing network. Check the ADB service permissions.");
        if ("DATAPATH_FAILED".equals(code)) return AppLanguageKt.tr(
                "تعذر تشغيل محرك نقل بيانات البث. أعد المحاولة، وإذا تكررت المشكلة تواصل مع الدعم.",
                "The broadcast data engine could not start. Retry, or contact support if the problem persists.");
        if ("VPN_FAILED".equals(code)) return AppLanguageKt.tr(
                "تعذر ربط البث باتصال VPN. تحقق من اتصال VPN ثم أعد المحاولة.",
                "Sharing could not attach to the VPN. Check the VPN connection and retry.");
        if ("UPSTREAM_SELECTION_FAILED".equals(code)) return AppLanguageKt.tr(
                "رفض النظام اختيار شبكة البث. تحقق من توافق مكوّن مشاركة الشبكة.",
                "Android rejected the sharing upstream. Check tethering-module compatibility.");
        if ("HOTSPOT_FAILED".equals(code)) return AppLanguageKt.tr(
                "رفض الهاتف تشغيل نقطة الاتصال. جرّب نطاق 2.4 غيغاهرتز من إعدادات نقطة الاتصال.",
                "The phone refused to start its hotspot. Try the 2.4 GHz band in hotspot settings.");
        if ("UPSTREAM_VERIFICATION_FAILED".equals(code)) return AppLanguageKt.tr(
                "بدأت نقطة الاتصال لكن لم يؤكد النظام توجيهها عبر شبكة البث، لذلك أُوقفت المحاولة.",
                "The hotspot started, but Android did not confirm the sharing route, so startup was stopped.");
        return operationResult("ERROR", false);
    }
}
