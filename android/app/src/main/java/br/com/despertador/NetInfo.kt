package br.com.despertador

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address

/** Retrato da rede atual do celular, para a aba de pareamento. */
data class NetSnapshot(
    val type: String,
    val ssid: String?,
    val ip: String?,
    val prefix: Int,
    val gateway: String?,
)

object NetInfo {
    fun snapshot(ctx: Context): NetSnapshot {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val net = cm.activeNetwork ?: return NetSnapshot("Sem conexão", null, null, 0, null)
        val caps = cm.getNetworkCapabilities(net)
        val type = when {
            caps == null -> "Desconhecida"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Cabo (Ethernet)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados móveis"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Outra"
        }
        val lp = cm.getLinkProperties(net)
        val v4 = lp?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        val gateway = lp?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        val ssid = if (type == "Wi-Fi") wifiName(ctx) else null
        return NetSnapshot(type, ssid, v4?.address?.hostAddress, v4?.prefixLength ?: 0, gateway)
    }

    fun hasLocationPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** O Android só revela o nome do Wi-Fi com permissão de localização (e a localização ligada). */
    @Suppress("DEPRECATION")
    private fun wifiName(ctx: Context): String? {
        if (!hasLocationPermission(ctx)) return null
        val raw = ctx.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid ?: return null
        return raw.removeSurrounding("\"").takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }
}
