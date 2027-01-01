package com.zaneschepke.wireguardautotunnel.core.orchestration

import io.nekohasekai.libbox.NetworkInterfaceIterator

/**
 * Supplies libbox with a point-in-time view of Android's currently observable network interfaces.
 *
 * The caller should request a fresh iterator for each getInterfaces invocation. The returned
 * iterator is single-pass and owns an immutable snapshot, so later Android network changes cannot
 * mutate an iterator that libbox is already consuming.
 */
internal class AndroidLibboxNetworkInterfaceProvider(
    private val snapshotProvider: AndroidNetworkSnapshotProvider,
) {
    fun getInterfaces(): NetworkInterfaceIterator =
        AndroidLibboxNetworkInterfaceMapper.map(snapshotProvider.snapshot())
}
