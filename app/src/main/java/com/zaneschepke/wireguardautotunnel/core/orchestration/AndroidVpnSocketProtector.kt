package com.zaneschepke.wireguardautotunnel.core.orchestration

import java.io.IOException

/**
 * Fail-closed boundary for protecting sing-box control sockets from the VPN's own TUN routes.
 *
 * The production owner must supply [VpnService.protect] from the active sing-box VpnService.
 * This primitive deliberately does not retain descriptors or decide when sockets are created.
 */
internal class AndroidVpnSocketProtector(
    private val protectDescriptor: (Int) -> Boolean,
) {
    @Throws(IOException::class)
    fun protect(fd: Int) {
        if (fd < 0) {
            throw IOException("Cannot protect an invalid socket descriptor")
        }

        val protected =
            try {
                protectDescriptor(fd)
            } catch (failure: SecurityException) {
                throw IOException("Android denied VPN socket protection", failure)
            }

        if (!protected) {
            throw IOException("Android failed to protect the VPN control socket")
        }
    }
}
