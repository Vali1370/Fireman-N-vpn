package com.zaneschepke.wireguardautotunnel.core.orchestration

/**
 * Owns the lifetime of a file descriptor handed to libbox.
 *
 * The Android service should create this lease immediately after establishing its
 * ParcelFileDescriptor, pass [fileDescriptor] to libbox, and close the lease only after the core
 * has stopped using the descriptor. Closing is idempotent and the descriptor cannot be retrieved
 * after closure begins.
 *
 * If [closeResource] throws, the failure is propagated. The lease remains closed because ownership
 * has already been relinquished; the surrounding engine lifecycle must remain FAILED and must not
 * start another VPN engine on the assumption that the descriptor was released successfully.
 */
internal class TunDescriptorLease(
    private val descriptor: Int,
    private val closeResource: () -> Unit,
) : AutoCloseable {
    private val lock = Any()
    private var closed = false

    fun fileDescriptor(): Int =
        synchronized(lock) {
            check(!closed) { "TUN descriptor lease is already closed" }
            descriptor
        }

    override fun close() {
        val shouldClose =
            synchronized(lock) {
                if (closed) {
                    false
                } else {
                    closed = true
                    true
                }
            }

        if (shouldClose) {
            closeResource()
        }
    }
}
