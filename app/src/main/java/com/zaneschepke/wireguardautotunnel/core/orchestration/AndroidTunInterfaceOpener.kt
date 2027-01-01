package com.zaneschepke.wireguardautotunnel.core.orchestration

import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import io.nekohasekai.libbox.TunOptions

/**
 * Opens the Android TUN requested by libbox and transfers descriptor ownership to a lease.
 *
 * The returned lease must be retained by the owning VPN service and closed only after libbox has
 * completely stopped using the descriptor. This class does not start or stop libbox itself.
 */
internal object AndroidTunInterfaceOpener {
    private const val VPN_SESSION_NAME = "Fireman VPN"

    fun open(
        service: VpnService,
        options: TunOptions,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): TunDescriptorLease {
        val snapshot = TunOptionsSnapshot.from(options)
        val plan = AndroidTunConfigurationPlanner.create(snapshot, sdkInt)
        val builder = service.Builder().setSession(VPN_SESSION_NAME)

        AndroidTunConfigurationApplier.apply(builder, plan, sdkInt)

        val descriptor = builder.establish() ?: error("Failed to establish Fireman VPN TUN")

        return descriptor.toLease()
    }

    private fun ParcelFileDescriptor.toLease(): TunDescriptorLease {
        val rawDescriptor =
            try {
                fd
            } catch (failure: Exception) {
                try {
                    close()
                } catch (closeFailure: Exception) {
                    failure.addSuppressed(closeFailure)
                }
                throw failure
            }

        return TunDescriptorLease(rawDescriptor) {
            close()
        }
    }
}
