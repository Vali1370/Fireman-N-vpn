package com.zaneschepke.wireguardautotunnel.ui.screens.settings.proxy

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zaneschepke.wireguardautotunnel.R
import com.zaneschepke.wireguardautotunnel.domain.model.ProxyProfile
import com.zaneschepke.wireguardautotunnel.domain.model.ProxyShareLinkParser
import com.zaneschepke.wireguardautotunnel.domain.repository.ProxyProfileRepository
import com.zaneschepke.wireguardautotunnel.ui.common.label.GroupLabel
import com.zaneschepke.wireguardautotunnel.ui.common.textbox.ConfigurationTextBox
import io.github.g00fy2.quickie.QRResult
import io.github.g00fy2.quickie.ScanQRCode
import java.io.ByteArrayOutputStream
import java.util.concurrent.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun ProxyProfilesScreen(repository: ProxyProfileRepository = koinInject()) {
    val profiles by repository.profiles.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var shareLink by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val qrScanner =
        rememberLauncherForActivityResult(ScanQRCode()) { result ->
            if (result is QRResult.QRSuccess) {
                val scannedText = result.content.rawValue?.trim()
                if (scannedText.isNullOrBlank()) {
                    message = context.getString(R.string.proxy_qr_empty)
                } else {
                    try {
                        ProxyShareLinkParser.parse(scannedText)
                        shareLink = scannedText
                        message = context.getString(R.string.proxy_qr_loaded)
                    } catch (error: IllegalArgumentException) {
                        message = error.message ?: context.getString(R.string.proxy_qr_invalid)
                    }
                }
            } else if (result is QRResult.QRError) {
                message = context.getString(R.string.proxy_qr_scan_failed)
            } else if (result is QRResult.QRMissingPermission) {
                message = context.getString(R.string.proxy_qr_camera_permission)
            }
        }

    val filePicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            if (uri != null) {
                try {
                    val imported =
                        context.contentResolver.openInputStream(uri)?.use {
                            readBoundedText(it, MAX_IMPORT_BYTES)
                        } ?: throw IllegalArgumentException("Could not open selected file")
                    val candidate =
                        imported.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() }
                            ?: throw IllegalArgumentException("Selected file is empty")
                    ProxyShareLinkParser.parse(candidate)
                    shareLink = candidate
                    message = context.getString(R.string.proxy_file_loaded)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    message = error.message ?: context.getString(R.string.proxy_file_import_failed)
                }
            }
        }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GroupLabel(stringResource(R.string.proxy_profiles))
        Text(
            text = stringResource(R.string.proxy_profiles_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ConfigurationTextBox(
            value = shareLink,
            onValueChange = {
                shareLink = it
                message = null
            },
            label = stringResource(R.string.proxy_share_link),
            hint = stringResource(R.string.proxy_share_link_hint),
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = { qrScanner.launch(null) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.scan_proxy_qr))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val copiedText =
                        clipboard.primaryClip
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.coerceToText(context)
                            ?.toString()
                            ?.trim()
                    if (copiedText.isNullOrBlank()) {
                        message = context.getString(R.string.proxy_clipboard_empty)
                    } else {
                        try {
                            ProxyShareLinkParser.parse(copiedText)
                            shareLink = copiedText
                            message = context.getString(R.string.proxy_clipboard_loaded)
                        } catch (error: IllegalArgumentException) {
                            message =
                                error.message
                                    ?: context.getString(R.string.proxy_file_import_failed)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.paste_proxy_clipboard))
            }
            OutlinedButton(
                onClick = {
                    filePicker.launch(
                        arrayOf("text/*", "application/json", "application/octet-stream"),
                    )
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.import_proxy_file))
            }
        }
        Button(
            onClick = {
                val parsed =
                    try {
                        ProxyShareLinkParser.parse(shareLink)
                    } catch (error: IllegalArgumentException) {
                        message = error.message ?: "Invalid proxy link"
                        return@Button
                    }
                isSaving = true
                scope.launch {
                    try {
                        repository.save(
                            ProxyProfile(
                                name = parsed.name,
                                protocol = parsed.protocol,
                                configuration = parsed.configuration,
                                endpointHost = parsed.endpointHost,
                                endpointPort = parsed.endpointPort,
                                position = profiles.size,
                            ),
                        )
                        shareLink = ""
                        message = "Server profile saved securely"
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        message = error.message ?: "Could not save this profile"
                    } finally {
                        isSaving = false
                    }
                }
            },
            enabled = shareLink.isNotBlank() && !isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.add_proxy_profile))
        }

        message?.let {
            Text(
                text = it,
                color =
                    if (
                        it.contains("saved", ignoreCase = true) ||
                            it == context.getString(R.string.proxy_file_loaded) ||
                            it == context.getString(R.string.proxy_clipboard_loaded)
                    ) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                style = MaterialTheme.typography.bodySmall,
            )
        }

        GroupLabel(stringResource(R.string.saved_proxy_profiles))
        if (profiles.isEmpty()) {
            Text(
                text = stringResource(R.string.no_proxy_profiles),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            profiles.forEach { profile ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text =
                                    "${profile.protocol} • ${profile.endpointHost}:${profile.endpointPort}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        repository.delete(profile.id)
                                        message = "Profile deleted"
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        message = error.message ?: "Could not delete this profile"
                                    }
                                }
                            },
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.delete_proxy_profile),
                            )
                        }
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.proxy_profiles_security_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun readBoundedText(input: java.io.InputStream, maxBytes: Int): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (output.size() + count > maxBytes) {
            throw IllegalArgumentException("Selected file exceeds the 32 KB import limit")
        }
        output.write(buffer, 0, count)
    }
    return output.toByteArray().toString(Charsets.UTF_8)
}

private const val MAX_IMPORT_BYTES = 32 * 1024
