package com.zaneschepke.wireguardautotunnel.core.orchestration

import io.nekohasekai.libbox.InterfaceUpdateListener
import java.io.Closeable

/**
 * Adapts Android default-network observations to libbox 1.14.10's listener contract.
 *
 * The pinned Android reference client reports the interface name/index with both optional
 * network-cost flags set to false. This adapter follows that behavior; it does not infer
 * expensive/constrained semantics from Android's metered capability.
 */
internal class AndroidLibboxDefaultInterfaceMonitor(
    private val networkChangeMonitor: AndroidNetworkChangeMonitor,
    private val snapshotProvider: AndroidNetworkSnapshotProvider,
    private val onFailure: (Exception) -> Unit,
) {
    fun start(listener: InterfaceUpdateListener): Closeable =
        networkChangeMonitor.start(
            onChanged = { snapshots ->
                val defaultNetwork = snapshots.firstOrNull { it.isDefault }
                when {
                    defaultNetwork != null -> {
                        val index = defaultNetwork.interfaceIndex
                        if (index == null) {
                            onFailure(
                                IllegalStateException(
                                    "The default network interface index is unavailable",
                                ),
                            )
                        } else {
                            listener.updateDefaultInterface(
                                defaultNetwork.interfaceName,
                                index,
                                false,
                                false,
                            )
                        }
                    }
                    !snapshotProvider.hasDefaultNetwork() -> {
                        listener.updateDefaultInterface("", -1, false, false)
                    }
                    else -> {
                        onFailure(
                            IllegalStateException(
                                "The default network exists but its interface details are unavailable",
                            ),
                        )
                    }
                }
            },
            onFailure = onFailure,
        )
}
