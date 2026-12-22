package com.zaneschepke.wireguardautotunnel.ui.screens.settings.proxy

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zaneschepke.wireguardautotunnel.R
import com.zaneschepke.wireguardautotunnel.domain.model.ProxyProfile
import com.zaneschepke.wireguardautotunnel.domain.model.ProxyShareLinkParser
import com.zaneschepke.wireguardautotunnel.domain.repository.ProxyProfileRepository
import com.zaneschepke.wireguardautotunnel.ui.common.label.GroupLabel
import com.zaneschepke.wireguardautotunnel.ui.common.textbox.ConfigurationTextBox
import java.util.concurrent.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun ProxyProfilesScreen(repository: ProxyProfileRepository = koinInject()) {
    val profiles by repository.profiles.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var shareLink by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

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
        Button(
            onClick = {
                val parsed = try {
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
                color = if (it.contains("saved", ignoreCase = true)) {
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
                                text = "${profile.protocol} • ${profile.endpointHost}:${profile.endpointPort}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repository.delete(profile.id)
                                    message = "Profile deleted"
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
