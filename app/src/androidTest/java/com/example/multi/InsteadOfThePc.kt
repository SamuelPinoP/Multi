package com.example.multi

import com.example.multi.testutil.LocalServer
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * Takes what the app sends to the AI Multi on the PC to a [server] on the phone itself. The PC's is the only address
 * the app may use http with (AiMultiAddressTest), and it stays that way.
 */
internal class InsteadOfThePc(server: LocalServer) : ProxySelector() {
    private val pc = URI(BuildConfig.AI_MULTI_URL).host
    private val proxy = URI(server.origin).let { Proxy(Proxy.Type.HTTP, InetSocketAddress(it.host, it.port)) }

    override fun select(uri: URI?): List<Proxy> = listOf(if (uri?.host == pc) proxy else Proxy.NO_PROXY)
    override fun connectFailed(uri: URI?, address: SocketAddress?, error: IOException?) = Unit
}
