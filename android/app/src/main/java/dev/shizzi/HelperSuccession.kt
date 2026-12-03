package dev.shizzi

import android.os.Process
import java.io.File

/** Backported from Shizzi c22f24f (MIT; see THIRD_PARTY_NOTICES.md). */
fun otherHelperPids(commandLines: Map<Int, String>, ownPid: Int, processName: String): List<Int> =
    commandLines.filter { (pid, commandLine) ->
        pid != ownPid && commandLine.substringBefore('\u0000').trim() == processName
    }.keys.sorted()

internal fun isBroadcastHelperName(name: String, packageName: String): Boolean =
    name == "$packageName:probe" || name == "$packageName:user_service"

/**
 * Old helpers without destroy() survive removal from Shizuku's service records.
 * Their delayed teardown can stop a newly started hotspot (upstream issue #87).
 */
class HelperSuccession {
    fun retirePredecessors() {
        val name = File("/proc/self/cmdline").readText().substringBefore('\u0000').trim()
        // Never target the app, VPN, shared ADB server, external Shizzi, or
        // another package's helper even if called from an unexpected process.
        // ServiceStarter supplies :probe in debug builds; Shizuku's
        // DdmHandleAppName uses :user_service when no debug-name was supplied.
        check(isBroadcastHelperName(name, BuildConfig.APPLICATION_ID)) { "Unexpected broadcast helper process" }
        val deadline = System.currentTimeMillis() + WAIT_MS
        var others = readOthers(name)
        while (others.isNotEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_MS)
            others = readOthers(name)
        }
        if (others.isEmpty()) return
        SessionLog.warn("older broadcast helper did not exit after ${WAIT_MS}ms; retiring it")
        others.forEach { pid ->
            // Re-read identity at signal time; do not act on an old PID snapshot.
            if (pid in readOthers(name)) Process.killProcess(pid)
        }
        val exitDeadline = System.currentTimeMillis() + WAIT_MS
        while (readOthers(name).isNotEmpty() && System.currentTimeMillis() < exitDeadline) {
            Thread.sleep(POLL_MS)
        }
        check(readOthers(name).isEmpty()) { "Previous broadcast helper has not exited" }
    }

    private fun readOthers(name: String): List<Int> {
        val uid = Process.myUid().toString()
        val commandLines = File("/proc").listFiles().orEmpty().mapNotNull { entry ->
            val pid = entry.name.toIntOrNull() ?: return@mapNotNull null
            runCatching {
                val owner = File(entry, "status").useLines { lines ->
                    lines.firstOrNull { it.startsWith("Uid:") }?.split(Regex("\\s+"))?.getOrNull(1)
                }
                if (owner == uid) pid to File(entry, "cmdline").readText() else null
            }.getOrNull()
        }.toMap()
        return otherHelperPids(commandLines, Process.myPid(), name)
    }

    private companion object {
        const val WAIT_MS = 6_000L
        const val POLL_MS = 250L
    }
}
