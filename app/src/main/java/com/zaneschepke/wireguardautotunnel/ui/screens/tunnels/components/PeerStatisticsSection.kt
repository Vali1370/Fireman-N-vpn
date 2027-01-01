package com.zaneschepke.wireguardautotunnel.ui.screens.tunnels.components

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wgtunnel.parser.ActivePeer
import com.zaneschepke.wireguardautotunnel.R
import com.zaneschepke.wireguardautotunnel.domain.model.DisplaySettings
import com.zaneschepke.wireguardautotunnel.domain.model.TrafficCounterSample
import com.zaneschepke.wireguardautotunnel.domain.model.TrafficRate
import com.zaneschepke.wireguardautotunnel.domain.model.TrafficRateCalculator
import com.zaneschepke.wireguardautotunnel.util.extensions.abbreviateKey
import com.zaneschepke.wireguardautotunnel.util.extensions.toAgoDisplay

@Composable
fun PeerStatisticsSection(peer: ActivePeer, now: Long, display: DisplaySettings) {
    val context = LocalContext.current
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.outline

    val rxBytes = (peer.rxBytes ?: 0L).coerceAtLeast(0L)
    val txBytes = (peer.txBytes ?: 0L).coerceAtLeast(0L)
    val rateCalculator = remember(peer.publicKey) { TrafficRateCalculator() }
    var trafficRate by remember(peer.publicKey) { mutableStateOf<TrafficRate?>(null) }

    // The backend exposes cumulative byte counters. Sample them against Android's monotonic
    // clock so wall-clock changes cannot create bogus transfer speeds.
    LaunchedEffect(peer.publicKey, rxBytes, txBytes, now) {
        trafficRate =
            rateCalculator.update(
                TrafficCounterSample(
                    rxBytes = rxBytes,
                    txBytes = txBytes,
                    sampledAtNanos = SystemClock.elapsedRealtimeNanos(),
                ),
            )
    }

    val rx = Formatter.formatFileSize(context, rxBytes)
    val tx = Formatter.formatFileSize(context, txBytes)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (display.showPeerDetails) {
            StatText(
                text = stringResource(R.string.peer_template, peer.publicKey.abbreviateKey()),
                style = style,
                color = color,
            )
        }

        if (display.showPeerDetails) {
            TransferStatsRow(rx = rx, tx = tx, style = style, color = color)
            trafficRate?.let { rate ->
                StatText(
                    text =
                        stringResource(
                            R.string.transfer_rate_template,
                            Formatter.formatFileSize(context, rate.rxBytesPerSecond),
                            Formatter.formatFileSize(context, rate.txBytesPerSecond),
                        ),
                    style = style,
                    color = color,
                )
            }
        }

        if (display.showPeerDetails) {
            StatText(
                text =
                    stringResource(
                        R.string.handshake_template,
                        peer.lastHandshakeSeconds?.toAgoDisplay(now)
                            ?: stringResource(R.string.never).lowercase(),
                    ),
                style = style,
                color = color,
            )
        }
        if (display.showEndpoint) {
            peer.endpoint?.let {
                StatText(
                    stringResource(R.string.endpoint_template, it),
                    style = style,
                    color = color,
                )
            }
        }
    }
}
