package com.zaneschepke.wireguardautotunnel.core.orchestration

import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import java.io.Closeable
import java.util.IdentityHashMap

/**
 * Service-owned bridge for the libbox network-discovery and default-interface-monitor callbacks.
 *
 * This is intentionally not a PlatformInterface implementation. The eventual service adapter
 * delegates its getInterfaces/startDefaultInterfaceMonitor/closeDefaultInterfaceMonitor methods
 * here, while implementing the rest of the generated libbox contract separately.
 *
 * The registry keys listeners by object identity, matching callback registration ownership rather
 * than any user-defined equals implementation. The owner must call closeAll() during serialized
 * service teardown and must not report a stopped VPN service until it returns successfully.
 */
internal class AndroidLibboxNetworkMonitorRegistry(
    private val interfaceProvider: AndroidLibboxNetworkInterfaceProvider,
    private val defaultInterfaceMonitor: AndroidLibboxDefaultInterfaceMonitor,
) : Closeable {
    private val lock = Any()
    private val registrations = IdentityHashMap<InterfaceUpdateListener, Closeable>()
    private var closed = false

    fun getInterfaces(): NetworkInterfaceIterator =
        synchronized(lock) {
            check(!closed) { "The libbox network adapter is closed" }
            interfaceProvider.getInterfaces()
        }

    fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        synchronized(lock) {
            check(!closed) { "The libbox network adapter is closed" }

            // Do not discard the old registration unless it was successfully closed.
            registrations[listener]?.let { previous ->
                previous.close()
                if (registrations[listener] === previous) {
                    registrations.remove(listener)
                }
            }
            registrations[listener] = defaultInterfaceMonitor.start(listener)
        }
    }

    fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val registration = synchronized(lock) { registrations[listener] } ?: return
        registration.close()
        synchronized(lock) {
            if (registrations[listener] === registration) {
                registrations.remove(listener)
            }
        }
    }

    /**
     * Closes every outstanding callback even if one unregister operation fails.
     * Failed registrations remain retained so a later closeAll() can retry cleanup.
     */
    override fun close() = closeAll()

    fun closeAll() {
        val pending =
            synchronized(lock) {
                closed = true
                registrations.entries.map { it.key to it.value }
            }

        var failure: Exception? = null
        pending.forEach { (listener, registration) ->
            try {
                registration.close()
                synchronized(lock) {
                    if (registrations[listener] === registration) {
                        registrations.remove(listener)
                    }
                }
            } catch (closeFailure: Exception) {
                if (failure == null) {
                    failure = closeFailure
                } else {
                    failure?.addSuppressed(closeFailure)
                }
            }
        }
        failure?.let { throw it }
    }
}
