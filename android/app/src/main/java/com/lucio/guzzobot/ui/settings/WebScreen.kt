package com.lucio.guzzobot.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lucio.guzzobot.R
import com.lucio.guzzobot.data.web.WebAccess
import com.lucio.guzzobot.ui.chat.ChatViewModel
import kotlinx.coroutines.launch

/**
 * Accesso al web: acceso o spento, e con quale motore di ricerca.
 *
 * Senza chiavi il modello legge comunque qualsiasi pagina e cerca su
 * Wikipedia; con una chiave Tavily (gratuita, senza carta) cerca nel web
 * intero. La strada consigliata è la prima della lista e costa un minuto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(viewModel: ChatViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var tavily by remember { mutableStateOf(viewModel.webKey(WebAccess.TAVILY_SECRET)) }
    var brave by remember { mutableStateOf(viewModel.webKey(WebAccess.BRAVE_SECRET)) }
    var testing by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<String?>(null) }

    val engine = when {
        tavily.isNotBlank() -> "Tavily"
        brave.isNotBlank() -> "Brave Search"
        else -> null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.web_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 36.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.web_access),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.web_access_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.webAccess, onCheckedChange = viewModel::setWebAccess)
            }

            Text(
                text = if (engine != null) {
                    stringResource(R.string.web_engine_full, engine)
                } else {
                    stringResource(R.string.web_engine_wikipedia)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (engine != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionTitle(stringResource(R.string.web_tavily_title))
            Text(
                text = stringResource(R.string.web_tavily_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                text = stringResource(R.string.web_tavily_steps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Button(
                onClick = { uri.openUri(WebAccess.TAVILY_SIGNUP) },
                modifier = Modifier.padding(horizontal = 20.dp),
            ) {
                Text(stringResource(R.string.web_tavily_get))
            }
            KeyField(
                label = stringResource(R.string.web_tavily_key),
                value = tavily,
                onChange = {
                    tavily = it
                    outcome = null
                    viewModel.setWebKey(WebAccess.TAVILY_SECRET, it)
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SectionTitle(stringResource(R.string.web_brave_title))
            Text(
                text = stringResource(R.string.web_brave_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            TextButton(
                onClick = { uri.openUri(WebAccess.BRAVE_SIGNUP) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text(stringResource(R.string.web_brave_get))
            }
            KeyField(
                label = stringResource(R.string.web_brave_key),
                value = brave,
                onChange = {
                    brave = it
                    outcome = null
                    viewModel.setWebKey(WebAccess.BRAVE_SECRET, it)
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    enabled = !testing,
                    onClick = {
                        testing = true
                        outcome = null
                        scope.launch {
                            outcome = try {
                                val result = viewModel.testWebSearch()
                                val first = result.lineSequence()
                                    .firstOrNull { it.trimStart().startsWith("1.") }
                                    ?.trim()?.removePrefix("1.")?.trim()
                                if (first != null) "✓ $first" else result.take(200)
                            } catch (error: Throwable) {
                                if (error is kotlinx.coroutines.CancellationException) throw error
                                "✗ " + (error.message ?: error.javaClass.simpleName)
                            }
                            testing = false
                        }
                    },
                ) {
                    Text(
                        if (testing) stringResource(R.string.web_testing) else stringResource(R.string.web_test),
                    )
                }
            }
            outcome?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (text.startsWith("✗")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            Text(
                text = stringResource(R.string.web_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
