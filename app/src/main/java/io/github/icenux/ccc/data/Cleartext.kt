package io.github.icenux.ccc.data

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Where plain http may go. The app allows cleartext as a whole (res/xml/network_security_config.xml: Android's
 * own rule can't name ranges of addresses), so this is the one gate: only the computer itself, a private network
 * or the tailnet — where ccc usually listens without a certificate and Tailscale encrypts the way there.
 * Anywhere else the token would travel readable.
 */
object Cleartext {
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /**
     * May plain http go to [host], judged by its name alone: localhost, a private or Tailscale address, or a
     * MagicDNS name (*.ts.net). A name says nothing about where it leads, so [gate] looks again at the address
     * the connection really reached.
     */
    fun allowed(host: String): Boolean {
        val name = host.lowercase().trimEnd('.')
        if (name == "localhost" || name.endsWith(".ts.net")) return true
        return literal(name)?.let(::allowed) ?: false
    }

    /** Loopback, RFC 1918, Tailscale's 100.64.0.0/10, and IPv6's unique local addresses (Tailscale's are among them). */
    fun allowed(address: InetAddress): Boolean {
        if (address.isLoopbackAddress) return true
        val bytes = address.address.map { it.toInt() and 0xFF }
        return when (address) {
            is Inet4Address -> address.isSiteLocalAddress || (bytes[0] == 100 && bytes[1] in 64..127)
            is Inet6Address -> bytes[0] and 0xFE == 0xFC
            else -> false
        }
    }

    /** [host] as an address when it is written as one; null for a name (which is never looked up here). */
    private fun literal(host: String): InetAddress? = when {
        IPV4.matches(host) -> {
            val octets = host.split('.').map { it.toInt() }
            if (octets.any { it > 255 }) null else InetAddress.getByAddress(ByteArray(4) { octets[it].toByte() })
        }
        // Only an IPv6 address has a colon, and getByName doesn't ask DNS about one.
        ':' in host -> runCatching { InetAddress.getByName(host) }.getOrNull()
        else -> null
    }

    /**
     * Refuses a plain http request whose connection ended somewhere else than [allowed]: a MagicDNS name answered
     * by a foreign DNS, or a redirect out of the private network. It runs once the connection stands and before
     * anything (the token) is written to it.
     */
    val gate = Interceptor { chain ->
        val request = chain.request()
        if (!request.isHttps) {
            val route = chain.connection()?.route()
            // Through a proxy the socket is the proxy's: only the host's own name is left to judge.
            val reached = route?.takeIf { it.proxy.type() == Proxy.Type.DIRECT }?.socketAddress?.address
            val fine = if (reached != null) allowed(reached) else allowed(request.url.host)
            if (!fine) throw IOException("Plain http only inside a private network or the tailnet: ${request.url.host}")
        }
        chain.proceed(request)
    }

    /** [builder] with the [gate], and never from https down to http (allowed as a whole, nothing else would stop it). */
    fun guard(builder: OkHttpClient.Builder): OkHttpClient.Builder =
        builder.followSslRedirects(false).addNetworkInterceptor(gate)
}
