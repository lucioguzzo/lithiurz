package com.lucio.guzzobot.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lucio.guzzobot.data.local.ModelSpend
import com.lucio.guzzobot.data.local.UsageEntity
import com.lucio.guzzobot.data.usage.Money
import com.lucio.guzzobot.data.usage.PriceBook
import com.lucio.guzzobot.data.usage.UsageKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Il contatore sempre davanti: nella barra in alto, quanto è costata la
 * conversazione aperta (o la giornata, se non ce n'è una aperta). Un tocco
 * apre il dettaglio.
 */
@Composable
fun CostChip(label: String, amount: Double, overBudget: Boolean, onClick: () -> Unit) {
    val tint = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Outlined.Payments, contentDescription = "Costi", tint = tint, modifier = Modifier.size(14.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = if (amount == 0.0) "$0" else Money.format(amount),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

/** La riga sotto una risposta: chi ha risposto, quanti token, quanto è costata. */
@Composable
fun MetaLine(model: String?, tokens: Long, costUsd: Double?, modifier: Modifier = Modifier) {
    if (tokens <= 0 && costUsd == null) return
    val parts = listOfNotNull(
        model?.takeIf { it.isNotBlank() },
        if (tokens > 0) Money.tokens(tokens) + " token" else null,
        Money.format(costUsd),
    )
    Text(
        text = parts.joinToString(" · "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = 8.dp, top = 2.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CostSheet(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val today by viewModel.spendToday.collectAsStateWithLifecycle()
    val month by viewModel.spendMonth.collectAsStateWithLifecycle()
    val chat by viewModel.conversationSpend.collectAsStateWithLifecycle()
    val conversation by viewModel.conversationId.collectAsStateWithLifecycle()
    val byModel by viewModel.spendByModel.collectAsStateWithLifecycle()
    val recent by viewModel.recentCharges.collectAsStateWithLifecycle()
    var editingBudget by remember { mutableStateOf(false) }
    var editingPrice by remember { mutableStateOf<ModelSpend?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Quanto stai spendendo", style = MaterialTheme.typography.titleLarge)
            Text(
                "Paghi solo quello che usi: ogni risposta qui sotto ha il suo conto.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (conversation != null) StatTile("Questa chat", chat, Modifier.weight(1f))
                StatTile("Oggi", today, Modifier.weight(1f))
                StatTile("Questo mese", month, Modifier.weight(1f))
            }

            // Il tetto del mese.
            val budget = settings.monthlyBudget.toDouble()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { editingBudget = true }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (budget > 0) {
                    val ratio = (month / budget).toFloat().coerceIn(0f, 1f)
                    Text(
                        "Tetto del mese: ${Money.format(month)} su ${Money.format(budget)}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    LinearProgressIndicator(
                        progress = { ratio },
                        color = if (month >= budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                    Text(
                        "Superato il tetto, GUZZOBOT chiede conferma prima di spendere ancora. Tocca per cambiarlo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text("Imposta un tetto mensile", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Oltre il tetto GUZZOBOT si ferma e ti chiede se continuare. Nessun abbonamento, nessuna sorpresa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (byModel.isNotEmpty()) {
                Text("Per modello, questo mese", style = MaterialTheme.typography.titleSmall)
                byModel.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { editingPrice = row }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.model, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${row.vendor} · ${row.calls} chiamate · ${Money.tokens(row.tokens)} token" +
                                    if (row.unknown > 0) " · prezzo non noto: tocca per impostarlo" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (row.unknown > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(Money.format(row.costUsd), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }

            if (recent.isNotEmpty()) {
                Text("Ultime chiamate", style = MaterialTheme.typography.titleSmall)
                recent.forEach { row -> RecentRow(row) }
            }

            Text(
                "Da dove vengono i prezzi: il listino ufficiale per DeepSeek (con le tariffe di punta " +
                    "e fuori punta), il catalogo pubblico di OpenRouter per gli altri. Chi usa OpenRouter " +
                    "vede il conto esatto che manda OpenRouter; per Google, OpenAI e gli altri chiamati " +
                    "direttamente è una stima sul listino del produttore. Le cifre sono in dollari, come " +
                    "fatturano i provider. Tocca un modello per scrivere tu il suo prezzo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = viewModel::refreshPrices) { Text("Aggiorna il listino") }
        }
    }

    if (editingBudget) {
        NumberDialog(
            title = "Tetto mensile in dollari",
            hint = "0 = nessun tetto",
            initial = settings.monthlyBudget.takeIf { it > 0f }?.toString().orEmpty(),
            onConfirm = { value ->
                viewModel.setMonthlyBudget(value?.toFloat() ?: 0f)
                editingBudget = false
            },
            onDismiss = { editingBudget = false },
        )
    }
    editingPrice?.let { row ->
        PriceDialog(
            model = row.model,
            onConfirm = { input, output ->
                viewModel.setPrice(row.vendor, row.model, input, output)
                editingPrice = null
            },
            onDismiss = { editingPrice = null },
        )
    }
}

@Composable
private fun StatTile(label: String, amount: Double, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = if (amount == 0.0) "$0" else Money.format(amount),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
private fun RecentRow(row: UsageEntity) {
    val time = remember(row.at) { SimpleDateFormat("d MMM HH:mm", Locale.ITALY).format(Date(row.at)) }
    val kind = runCatching { UsageKind.valueOf(row.kind).label }.getOrDefault(row.kind)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "$kind · ${row.model}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$time · ${Money.tokens(row.promptTokens)} in, ${Money.tokens(row.completionTokens)} out" +
                    if (row.estimated) " (stima)" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(Money.format(row.costUsd), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun NumberDialog(
    title: String,
    hint: String,
    initial: String,
    onConfirm: (Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(hint) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.replace(',', '.').toDoubleOrNull()) }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun PriceDialog(model: String, onConfirm: (Double?, Double?) -> Unit, onDismiss: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Prezzo di $model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Dollari per milione di token, come li scrive il listino del provider. Lascia vuoto per tornare al prezzo automatico.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Entrata ($ / 1M)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = output,
                    onValueChange = { output = it },
                    label = { Text("Uscita ($ / 1M)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(input.replace(',', '.').toDoubleOrNull(), output.replace(',', '.').toDoubleOrNull())
                },
            ) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Il tetto del mese è stato superato: si chiede prima di spendere ancora. */
@Composable
fun BudgetDialog(alert: ChatViewModel.BudgetAlert, onProceed: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Tetto del mese superato") },
        text = {
            Text(
                "Questo mese hai speso ${Money.format(alert.spent)} su un tetto di ${Money.format(alert.budget)}. " +
                    "Vuoi continuare lo stesso? Puoi cambiare il tetto toccando il contatore in alto.",
            )
        },
        confirmButton = { TextButton(onClick = onProceed) { Text("Continua") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Annulla") } },
    )
}

/** Usato per dare un nome leggibile al fornitore nelle schede. */
internal fun vendorLabel(vendor: String): String = when (vendor) {
    PriceBook.LOCAL -> "locale"
    else -> vendor
}
