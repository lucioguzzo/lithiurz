package com.lucio.guzzobot.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lucio.guzzobot.data.council.ClaimVerdict
import com.lucio.guzzobot.data.council.CouncilConfig
import com.lucio.guzzobot.data.council.CouncilEngine
import com.lucio.guzzobot.data.council.CouncilPhase
import com.lucio.guzzobot.data.council.CouncilProgress
import com.lucio.guzzobot.data.council.CouncilRecord
import com.lucio.guzzobot.data.council.MemberStatus
import com.lucio.guzzobot.data.council.Verification
import com.lucio.guzzobot.data.model.ModelRef
import com.lucio.guzzobot.data.usage.Money
import com.lucio.guzzobot.ui.components.GBotMark
import com.lucio.guzzobot.ui.components.SparkPulse
import com.lucio.guzzobot.ui.markdown.MarkdownText
import java.net.URI

internal val Agree = Color(0xFF3FA36B)

private val trustJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

/** Il verdetto salvato col messaggio, se c'è e si legge. */
internal fun councilOf(raw: String?): CouncilRecord? = raw?.let {
    runCatching { trustJson.decodeFromString(CouncilRecord.serializer(), it) }.getOrNull()
}

internal fun verificationOf(raw: String?): Verification? = raw?.let {
    runCatching { trustJson.decodeFromString(Verification.serializer(), it) }.getOrNull()
}
internal val Split = Color(0xFFE0A030)

/** Il colore della lettera di ogni consigliere. */
internal fun seatColor(label: String): Color = when (label) {
    "A" -> Color(0xFF5B8DEF)
    "B" -> Color(0xFFE0A030)
    "C" -> Color(0xFFA98BEA)
    "D" -> Color(0xFF3DB8A8)
    else -> Color(0xFF8A8A8A)
}

@Composable
internal fun SeatBadge(label: String, size: Int = 22) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(seatColor(label).copy(alpha = 0.18f))
            .border(1.dp, seatColor(label), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = seatColor(label))
    }
}

// --- Il Consiglio al lavoro ---------------------------------------------------

@Composable
fun CouncilProgressView(progress: CouncilProgress) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GBotMark(size = 30.dp)
            Column {
                Text("Il Consiglio al lavoro", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${progress.members.size} modelli · si controllano a vicenda",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PhaseStrip(progress.phase, progress.crossReview)
        progress.members.forEach { member ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SeatBadge(member.label)
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            member.model,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            statusLabel(member.status),
                            style = MaterialTheme.typography.labelSmall,
                            color = when (member.status) {
                                MemberStatus.FAILED -> MaterialTheme.colorScheme.error
                                MemberStatus.ANSWERED, MemberStatus.REVIEWED -> Agree
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (member.preview.isNotBlank()) {
                        Text(
                            member.preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            member.providerName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (member.status == MemberStatus.WRITING || member.status == MemberStatus.REVIEWING) {
                    SparkPulse(size = 14.dp)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Gavel, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Giudice: ${progress.judge} — " + when (progress.phase) {
                    CouncilPhase.JUDGING -> "sta scrivendo il verdetto…"
                    else -> "aspetta tutte le risposte"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun statusLabel(status: MemberStatus) = when (status) {
    MemberStatus.WRITING -> "sta scrivendo…"
    MemberStatus.ANSWERED -> "ha risposto"
    MemberStatus.REVIEWING -> "legge gli altri…"
    MemberStatus.REVIEWED -> "ha rivisto"
    MemberStatus.FAILED -> "non ha risposto"
}

@Composable
private fun PhaseStrip(phase: CouncilPhase, crossReview: Boolean) {
    val steps = buildList {
        add(CouncilPhase.ANSWERING to "Risposte")
        if (crossReview) add(CouncilPhase.REVIEWING to "Confronto")
        add(CouncilPhase.JUDGING to "Verdetto")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        steps.forEach { (step, label) ->
            val reached = step.ordinal <= phase.ordinal
            val current = step == phase
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (current) FontWeight.Bold else FontWeight.Normal),
                    color = if (reached) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

// --- Il verdetto ----------------------------------------------------------------

@Composable
fun VerdictCard(record: CouncilRecord) {
    val verdict = record.verdict
    var showMembers by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GBotMark(size = 28.dp, animated = false)
            Column(modifier = Modifier.weight(1f)) {
                Text("Il verdetto del Consiglio", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${record.members.count { it.error == null }} modelli · giudice ${record.judge}" +
                        if (record.crossReview) " · con confronto" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (record.costUsd != null || record.tokens > 0) {
                Text(Money.format(record.costUsd), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (verdict != null) {
            val agree = verdict.agree.size
            val split = verdict.disagree.size
            if (agree + split > 0) {
                Text(
                    "D'accordo su $agree ${if (agree == 1) "punto" else "punti"}, divisi su $split",
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                ) {
                    if (agree > 0) Box(Modifier.weight(agree.toFloat()).height(8.dp).background(Agree))
                    if (split > 0) Box(Modifier.weight(split.toFloat()).height(8.dp).background(Split))
                }
            }
            if (verdict.agree.isNotEmpty()) {
                SectionTitle("Concordano tutti", Agree)
                verdict.agree.forEach { point ->
                    Bullet(Icons.Outlined.CheckCircle, Agree, point)
                }
            }
            if (verdict.disagree.isNotEmpty()) {
                SectionTitle("Si dividono", Split)
                verdict.disagree.forEach { dispute ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (dispute.topic.isNotBlank()) {
                            Text(dispute.topic, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        }
                        dispute.positions.forEach { position ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SeatBadge(position.member.take(1).uppercase(), size = 18)
                                Text(position.position, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (verdict.unknown.isNotEmpty()) {
                SectionTitle("Nessuno lo sa", MaterialTheme.colorScheme.onSurfaceVariant)
                verdict.unknown.forEach { point ->
                    Bullet(Icons.Outlined.HelpOutline, MaterialTheme.colorScheme.onSurfaceVariant, point)
                }
            }
            if (verdict.summary.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                ) {
                    Text("In breve", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(verdict.summary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            Text(
                "Il giudice non ha restituito un verdetto in forma: qui sotto il suo testo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { showMembers = !showMembers }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Le risposte dei consiglieri", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(
                if (showMembers) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(visible = showMembers) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                record.members.forEach { member ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SeatBadge(member.label)
                            Text(member.model, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (member.error != null) {
                            Text("Non ha risposto: ${member.error}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        } else {
                            SelectionContainer { MarkdownText(markdown = member.answer) }
                            if (member.review.isNotBlank()) {
                                Text("Dopo aver letto gli altri", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                SelectionContainer { MarkdownText(markdown = member.review) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, color: Color) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = color)
}

@Composable
private fun Bullet(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

// --- Non fidarti di me ----------------------------------------------------------

@Composable
fun VerifyProgress(step: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SparkPulse(size = 14.dp)
        Column {
            Text("Non fidarti di me: sto controllando", style = MaterialTheme.typography.labelLarge)
            Text(step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun VerificationCard(verification: Verification, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit) {
    var expanded by remember { mutableStateOf(verification.contradicted > 0) }
    val headerColor = when {
        verification.contradicted > 0 -> MaterialTheme.colorScheme.error
        verification.claims.isNotEmpty() && verification.uncertain == 0 -> Agree
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, headerColor.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = headerColor, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (verification.claims.isEmpty()) {
                        "Verifica: niente da controllare"
                    } else {
                        "Verifica: " + listOfNotNull(
                            verification.confirmed.takeIf { it > 0 }?.let { "$it ${if (it == 1) "confermata" else "confermate"}" },
                            verification.contradicted.takeIf { it > 0 }?.let { "$it ${if (it == 1) "smentita" else "smentite"}" },
                            verification.uncertain.takeIf { it > 0 }?.let { "$it non verificabil${if (it == 1) "e" else "i"}" },
                        ).joinToString(" · ")
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = headerColor,
                )
                if (verification.summary.isNotBlank()) {
                    Text(
                        verification.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (verification.claims.isNotEmpty()) {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                verification.claims.forEach { claim ->
                    val (icon, tint) = when (claim.verdict) {
                        ClaimVerdict.CONFIRMED -> Icons.Outlined.CheckCircle to Agree
                        ClaimVerdict.CONTRADICTED -> Icons.Outlined.Cancel to MaterialTheme.colorScheme.error
                        ClaimVerdict.UNCERTAIN -> Icons.Outlined.HelpOutline to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, contentDescription = claim.verdict.label, tint = tint, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(claim.claim, style = MaterialTheme.typography.bodyMedium)
                            if (claim.note.isNotBlank()) {
                                Text(claim.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            claim.sources.forEach { url ->
                                Text(
                                    "↗ " + domain(url),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { onOpenUrl(url) },
                                )
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Controllato da ${verification.model}" +
                            verification.engine.takeIf { it.isNotBlank() }?.let { " con $it" }.orEmpty() +
                            (verification.costUsd?.let { " · " + Money.format(it) } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("Nascondi") }
                }
            }
        }
    }
}

private fun domain(url: String): String =
    runCatching { URI(url).host?.removePrefix("www.") }.getOrNull() ?: url.take(40)

// --- Scegli i consiglieri -------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CouncilSheet(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val candidates = remember { viewModel.councilCandidates() }
    val costs = remember(candidates) { candidates.associateWith { viewModel.typicalCost(it) } }
    val chosen = remember { mutableStateListOf<ModelRef>().apply { addAll(viewModel.effectiveCouncil()) } }
    var judge by remember { mutableStateOf(settings.council.judge) }
    var crossReview by remember { mutableStateOf(settings.council.crossReview) }
    var verifier by remember { mutableStateOf(settings.verifierRef) }

    fun preset(pick: (List<ModelRef>) -> List<ModelRef>) {
        chosen.clear()
        chosen.addAll(pick(candidates).take(3))
    }

    /** Uno per provider, finché ce ne sono: modelli di famiglie diverse sbagliano in modi diversi. */
    fun spread(sorted: List<ModelRef>): List<ModelRef> {
        val picks = mutableListOf<ModelRef>()
        sorted.forEach { ref -> if (picks.size < 3 && picks.none { it.providerId == ref.providerId }) picks += ref }
        sorted.forEach { ref -> if (picks.size < 3 && ref !in picks) picks += ref }
        return picks
    }

    val estimate = run {
        val members = chosen.mapNotNull { costs[it] }
        if (members.size < chosen.size) {
            null
        } else {
            val judgeCost = (judge ?: ModelRef(settings.activeProviderId, settings.activeModel)).let {
                costs[it] ?: viewModel.typicalCost(it)
            }
            judgeCost?.let { members.sum() * (if (crossReview) 1.45 else 1.0) + it * 1.6 }
        }
    }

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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Il Consiglio", style = MaterialTheme.typography.titleLarge)
            Text(
                "Più AI che si controllano a vicenda: rispondono, si leggono, e un giudice ti dice " +
                    "dove sono d'accordo, dove no e cosa nessuno sa.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (candidates.isEmpty()) {
                Text(
                    "Nessun modello pronto: aggiungi la chiave di almeno un provider nelle impostazioni.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetChip("Economico", Modifier.weight(1f)) {
                        preset { list -> spread(list.sortedBy { costs[it] ?: Double.MAX_VALUE }) }
                    }
                    PresetChip("Bilanciato", Modifier.weight(1f)) {
                        chosen.clear()
                        chosen.addAll(viewModel.suggestedCouncil())
                    }
                    PresetChip("Massimo", Modifier.weight(1f)) {
                        preset { list -> spread(list.sortedByDescending { costs[it] ?: -1.0 }) }
                    }
                }
                Text(
                    "Consiglieri (${chosen.size}/${CouncilEngine.MAX_MEMBERS})",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                candidates.groupBy { it.providerId }.forEach { (providerId, refs) ->
                    Text(
                        viewModel.providerName(providerId),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    refs.forEach { ref ->
                        val selected = ref in chosen
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (selected) chosen.remove(ref) else if (chosen.size < CouncilEngine.MAX_MEMBERS) chosen.add(ref)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                            if (selected) {
                                SeatBadge(CouncilEngine.LABELS[chosen.indexOf(ref)], size = 20)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(ref.model, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                costs[ref]?.let { Money.format(it) + " / risp." } ?: "prezzo n.d.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Text("Giudice", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                RadioRow("Il modello della chat (${settings.activeModel})", judge == null) { judge = null }
                chosen.forEach { ref ->
                    RadioRow(ref.model, judge == ref) { judge = ref }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Confronto", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Ogni consigliere legge gli altri e si corregge prima del verdetto. Più affidabile, costa un po' di più.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = crossReview, onCheckedChange = { crossReview = it })
                }
                Text(
                    estimate?.let { "Costo stimato per domanda: circa ${Money.format(it)}" }
                        ?: "Costo stimato: non disponibile per tutti i modelli scelti",
                    style = MaterialTheme.typography.labelLarge,
                )
                if (chosen.size < 2) {
                    Text(
                        "Scegli almeno due consiglieri.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // «Non fidarti di me».
                Text("Non fidarti di me", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Verifica ogni risposta", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Dopo ogni risposta un altro modello estrae i fatti, li cerca sul web e ti dice " +
                                "quali reggono. Altrimenti lo fai a mano col tasto «Verifica».",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.autoVerify, onCheckedChange = viewModel::setAutoVerify)
                }
                Text("Chi verifica", style = MaterialTheme.typography.titleSmall)
                RadioRow("Automatico: un modello diverso da chi ha risposto", verifier == null) { verifier = null }
                candidates.take(12).forEach { ref ->
                    RadioRow(ref.model, verifier == ref) { verifier = ref }
                }
            }
            Button(
                onClick = {
                    viewModel.saveCouncil(CouncilConfig(members = chosen.toList(), judge = judge, crossReview = crossReview))
                    viewModel.setVerifierRef(verifier)
                    onDismiss()
                },
                enabled = candidates.isEmpty() || chosen.size >= 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text("Salva") }
        }
    }
}

@Composable
private fun PresetChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
