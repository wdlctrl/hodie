package app.personalos.server

import java.net.Inet4Address
import java.net.NetworkInterface

object Network {
    /** IPv4 da rede local (Wi-Fi/hotspot), para mostrar o endereço do painel na tela. */
    fun localIpv4(): String? =
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                // wlan primeiro; depois qualquer outra com IP privado (ex.: ap0 do hotspot)
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
}
