package dev.shizzi

import java.net.InetAddress

/** Use the active VPN's DNS, as Shizzi does, instead of forcing public DNS. */
fun chooseSessionDns(vpnDns: List<InetAddress>): List<InetAddress> =
    vpnDns.ifEmpty { listOf("2001:4860:4860::8888", "8.8.8.8").map(InetAddress::getByName) }
