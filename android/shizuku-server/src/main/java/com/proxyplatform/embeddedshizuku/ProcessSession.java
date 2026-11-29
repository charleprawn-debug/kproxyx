package com.proxyplatform.embeddedshizuku;

/** Reads the session column without splitting a possibly space-containing comm. */
final class ProcessSession {
    private ProcessSession() {}

    static int fromStat(String stat) {
        int nameEnd = stat.lastIndexOf(')');
        if (nameEnd < 0) throw new IllegalArgumentException("Malformed process stat");
        String[] fields = stat.substring(nameEnd + 1).trim().split("\\s+");
        if (fields.length < 4) throw new IllegalArgumentException("Missing process session");
        int session = Integer.parseInt(fields[3]);
        if (session <= 0) throw new IllegalArgumentException("Invalid process session");
        return session;
    }
}
