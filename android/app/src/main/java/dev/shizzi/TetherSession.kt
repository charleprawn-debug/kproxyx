package dev.shizzi

import android.content.Context
import android.os.Build
import android.util.Log
import org.json.JSONObject

enum class SessionState { IDLE, STARTING, ACTIVE, ERROR }

class TetherSession(private val context: Context) {

    private val testNetworkApi = TestNetworkApi(context)
    private val inspector = UpstreamInspector()

    private var resources: SessionResources? = null
    private var state = SessionState.IDLE
    private var detail = "not started"
    private var phase = SessionPhase.IDLE
    private var errorCode: String? = null
    private var interfaceName: String? = null

    private var activeSince: Long = 0
    private var vpnMode = VpnMode.AUTO

    @Volatile
    private var usbTethering = UsbTethering.NEVER

    private var watchdog: SessionWatchdog? = null
    private var events: TetheringEvents? = null
    private val teardown = SessionTeardown(context)
    private val downstream = DownstreamInspector()
    private val started = StartedDownstreams()
    private val usbLink = AndroidUsbLink(context, started)

    @Volatile
    private var usbDownstream = UsbDownstream(UsbTethering.NEVER, usbLink)

    private val vpn = VpnUpstream(context) { problem -> tearDownAfter(problem) }

    val isActive: Boolean get() = state == SessionState.ACTIVE

    fun start(mode: VpnMode = VpnMode.AUTO, usb: UsbTethering = UsbTethering.NEVER): String {
        if (isActive) return status()

        vpnMode = mode
        usbTethering = usb
        usbDownstream = UsbDownstream(usb, usbLink, SessionLog::info)
        state = SessionState.STARTING
        errorCode = null
        SessionLog.info(
            "session start requested (vpn mode ${mode.name.lowercase()}, " +
                "usb tethering ${usb.name.lowercase()})",
        )

        SessionLog.info(
            "device: ${Build.MANUFACTURER} ${Build.MODEL}, " +
                "android ${Build.VERSION.RELEASE} (sdk ${Build.VERSION.SDK_INT}), " +
                "contract ${TetherService.CONTRACT_VERSION}",
        )

        val startProblem = usbDownstream.startProblem()
        if (startProblem != null) {
            SessionLog.warn("start refused: $startProblem")
            state = SessionState.ERROR
            detail = startProblem
            return status()
        }

        return runCatching { bringUp() }
            .getOrElse { failure ->
                val failedPhase = phase
                Log.e(TAG, "start failed", failure)
                SessionLog.error(
                    "start failed at $failedPhase: ${failure.stackTraceToString()}",
                )
                // A cleanup exception must not hide the original failure.
                runCatching { stop() }.onFailure {
                    SessionLog.error("failed-start cleanup: ${it.stackTraceToString()}")
                }
                state = SessionState.ERROR
                phase = failedPhase
                errorCode = failedPhase.errorCode
                detail = "${failure.javaClass.simpleName}: ${failure.message}"
                status()
            }
    }

    private fun bringUp(): String {
        phase = SessionPhase.TEST_NETWORK
        val group = SessionResources(testNetworkApi, context.connectivityManager())
        resources = group

        val name = group.acquire(tunAddresses(), sessionDns(), AVAILABILITY_TIMEOUT_MS)
        interfaceName = name
        SessionLog.info("tun up: $name (mtu $TUN_MTU, $TUN_ADDRESS, $TUN_ADDRESS_V6)")

        phase = SessionPhase.DATAPATH
        group.startDatapath(TUN_MTU)
        SessionLog.info("datapath attached to $name")
        phase = SessionPhase.VPN
        followVpn(group)

        phase = SessionPhase.UPSTREAM_SELECTION
        preferTestNetworks()
        phase = SessionPhase.HOTSPOT
        val isTethered = restartDownstream()

        if (isTethered || !usbDownstream.canStartUntethered) {
            phase = SessionPhase.UPSTREAM_VERIFICATION
            verifyUpstream(name)
            SessionLog.info("upstream verified: $name is sole upstream")
        }

        state = SessionState.ACTIVE
        phase = SessionPhase.ACTIVE
        activeSince = System.currentTimeMillis()
        detail = "tethered clients routing through $name"

        teardown.installShutdownHook(started)
        startWatchdog(name)
        return status()
    }

    private fun followVpn(group: SessionResources) {
        if (vpnMode == VpnMode.NEVER) {
            SessionLog.info("vpn mode never: datapath left unbound")
            return
        }

        check(vpnMode != VpnMode.ALWAYS || vpn.isVpnPresent()) {
            "followVpn: vpn mode always requires an active VPN, none is connected"
        }
        vpn.follow(group)
    }

    private fun sessionDns(): List<java.net.InetAddress> {
        val vpnDns = if (vpnMode == VpnMode.NEVER) emptyList() else
            vpn.dnsServers().getOrElse {
                SessionLog.warn("could not read VPN DNS: ${it.message}")
                emptyList()
            }
        return chooseSessionDns(vpnDns)
    }

    private fun startWatchdog(name: String) {
        val checkUsb = { tethering: UpstreamObservation ->
            val usbReading = readDownstream(tethering, listOf(TetheringType.USB))
            usbDownstream.check(System.currentTimeMillis(), usbReading)
        }
        val guard = SessionWatchdog(name, checkDownstream = checkUsb, onEnd = ::endFromWatchdog)
        watchdog = guard
        guard.start()

        if (usbTethering == UsbTethering.NEVER) return
        events = TetheringEvents(context, guard::wake).also(TetheringEvents::register)
    }

    private fun endFromWatchdog(end: WatchdogEnd) {
        when (end) {
            is WatchdogEnd.Failed -> tearDownAfter(end.problem)
            is WatchdogEnd.Finished -> stop()
        }
    }

    private fun tearDownAfter(problem: String) {
        stop()

        val teardownProblem = detail.takeIf { state == SessionState.ERROR }
        state = SessionState.ERROR
        detail = when (teardownProblem) {
            null -> problem
            else -> "$problem; teardown incomplete: $teardownProblem"
        }
    }

    private fun preferTestNetworks() {
        val api = TetheringPreferenceApi(context)
        runCatching { api.setPreferTestNetworks(false) }
            .onFailure { SessionLog.warn("could not clear the stale test-network preference: ${it.message}") }
        api.setPreferTestNetworks(true)
    }

    /** True once a started downstream is tethered. */
    private fun restartDownstream(): Boolean {
        val control = DownstreamControl(context)
        val types = usbDownstream.typesToStart()
        val observed = inspector.observe()
        val active = if (observed.didTimeout) null else activeDownstreamTypes(observed.rawOutput)
        if (active == null) SessionLog.warn("cannot identify active downstreams; leaving unowned downstreams alone")
        val usbReading = readDownstream(observed, listOf(TetheringType.USB))
        val restart = planDownstreamRestart(types, active.orEmpty(), usbReading)
        control.stopTethering(restart.toStop)

        val outcomes = try {
            types.associateWith { type ->
                control.startTethering(type).also { result ->
                    if (result.first) started.add(type)
                }
            }
        } finally {
            // Restore unrelated tethering even when our start fails. Never
            // claim ownership of USB/Bluetooth/Ethernet that the user started.
            restart.toRestore.forEach { type ->
                val result = runCatching { control.startTethering(type) }
                    .getOrElse { false to "${it.cause?.message ?: it.message}" }
                if (!result.first) SessionLog.warn("${type.label} could not be restored: ${result.second}")
            }
        }
        val (succeeded, failed) = outcomes.entries.partition { it.value.first }

        val failures = failed.map { (type, outcome) -> "${type.label} did not start (${outcome.second})" }
        check(succeeded.isNotEmpty()) { "restartDownstream: ${failures.joinToString("; ")}" }

        failures.forEach(SessionLog::warn)
        return awaitDownstreamTethered(succeeded.map { it.key })
    }

    private fun awaitDownstreamTethered(types: List<TetheringType>): Boolean {
        val deadline = System.currentTimeMillis() + DOWNSTREAM_SETTLE_MS
        val downstream = DownstreamInspector()

        while (System.currentTimeMillis() < deadline) {

            if (downstream.findTetheredDownstream(types) is DownstreamReading.Tethered) {
                SessionLog.info("downstream tethered")
                return true
            }
            Thread.sleep(DOWNSTREAM_POLL_MS)
        }

        val hint = if (TetheringType.USB in types) " (is a USB cable connected to a computer?)" else ""
        SessionLog.warn("downstream not tethered after ${DOWNSTREAM_SETTLE_MS}ms$hint; continuing")
        return false
    }

    private fun verifyUpstream(name: String) {
        val deadline = System.currentTimeMillis() + UPSTREAM_SETTLE_MS
        var observed = liveUpstreams(name)

        while (System.currentTimeMillis() < deadline) {
            if (observed.isNotEmpty() && observed.all { it == name }) return
            Thread.sleep(UPSTREAM_POLL_MS)
            observed = liveUpstreams(name)
        }
        error("verifyUpstream: expected only $name, tethering reports $observed")
    }

    private fun liveUpstreams(owned: String): List<String> =
        inspector.observe().liveInterfaceNames(owned)

    fun stop(): String {
        watchdog?.stop()
        watchdog = null
        events?.unregister()
        events = null
        vpn.stop()
        teardown.removeShutdownHook()

        val summary = if (activeSince == 0L) null else sessionSummary()

        val downstreamProblem = teardown.releaseDownstream(started.types)
        started.clear()

        teardown.releaseUpstreamSelection(interfaceName)

        val releaseProblems = resources?.release().orEmpty()
        resources = null

        interfaceName = null
        activeSince = 0
        state = if (downstreamProblem == null) SessionState.IDLE else SessionState.ERROR
        phase = SessionPhase.IDLE
        errorCode = if (downstreamProblem == null) null else "STOP_FAILED"
        detail = downstreamProblem ?: "stopped"

        when (downstreamProblem) {
            null -> SessionLog.info("session stopped; downstream confirmed down")
            else -> SessionLog.error("teardown: $downstreamProblem")
        }
        if (releaseProblems.isNotEmpty()) {
            SessionLog.warn("${releaseProblems.size} resource(s) not released cleanly")
        }
        summary?.let(SessionLog::info)
        return status()
    }

    private fun sessionSummary(): String {
        val traffic = interfaceName?.let(InterfaceCounters::read) ?: Traffic()
        val elapsed = when (activeSince) {
            0L -> 0L
            else -> System.currentTimeMillis() - activeSince
        }

        return describeSession(elapsed, traffic)
    }


    fun status(): String = JSONObject().apply {
        put("state", state.name)
        put("detail", detail)
        put("phase", phase.name)
        put("errorCode", errorCode ?: JSONObject.NULL)
        put("isWaitingForUsb", isActive && usbDownstream.isWaitingForUsb)
        put("interface", interfaceName ?: JSONObject.NULL)

        put("isVpnBound", vpn.isBound)
        put("isVpnBypassed", isVpnBypassed())

        val traffic = interfaceName?.let(InterfaceCounters::read) ?: Traffic()
        put("bytesUp", traffic.up)
        put("bytesDown", traffic.down)
        put("clientCount", if (isActive) downstream.countDevices(usbTethering.types) else 0)
    }.toString()

    private fun isVpnBypassed(): Boolean {
        if (vpnMode != VpnMode.NEVER) return false
        if (!isActive) return false

        return vpn.isVpnPresent()
    }

    private fun tunAddresses() = listOf(
        buildLinkAddress(java.net.InetAddress.getByName(TUN_ADDRESS), TUN_PREFIX_LENGTH),
        buildLinkAddress(java.net.InetAddress.getByName(TUN_ADDRESS_V6), TUN_PREFIX_LENGTH_V6),
    )

    private companion object {
        const val TAG = "TetherSession"
        const val TUN_ADDRESS = "192.0.2.2"
        const val TUN_PREFIX_LENGTH = 24

        const val TUN_ADDRESS_V6 = "2001:db8::2"
        const val TUN_PREFIX_LENGTH_V6 = 64

        const val TUN_MTU = 1500
        const val AVAILABILITY_TIMEOUT_MS = 10_000
        const val UPSTREAM_SETTLE_MS = 8_000L
        const val UPSTREAM_POLL_MS = 500L

        const val DOWNSTREAM_SETTLE_MS = 10_000L
        const val DOWNSTREAM_POLL_MS = 500L
    }
}
