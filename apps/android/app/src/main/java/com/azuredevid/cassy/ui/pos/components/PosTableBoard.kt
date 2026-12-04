package com.azuredevid.cassy.ui.pos.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.azuredevid.cassy.R
import com.azuredevid.cassy.domain.repository.PosTable
import com.azuredevid.cassy.ui.designsystem.CassyCard
import com.azuredevid.cassy.ui.designsystem.CassyDimens
import com.azuredevid.cassy.ui.designsystem.CassyPrimaryButton
import com.azuredevid.cassy.ui.designsystem.CassySecondaryButton
import com.azuredevid.cassy.ui.designsystem.CassyStatusBadge
import com.azuredevid.cassy.ui.designsystem.CassyToastTone
import com.azuredevid.cassy.ui.designsystem.CassyTonalButton
import com.azuredevid.cassy.ui.theme.statusErrBg
import com.azuredevid.cassy.ui.theme.statusOkBg
import com.azuredevid.cassy.ui.theme.statusWarnBg
import java.text.NumberFormat

/**
 * SCAMPER Unified Floor Board for dine-in POS: Zone & Status filters, timer/merge/unpaid visual cues,
 * 1-tap selection for billing, and inline 1-2 tap floor actions (Move, Merge, Split, +15/+30m, Clear Table).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PosTableBoard(
    tables: List<PosTable>,
    isLoading: Boolean,
    selectedTableId: String?,
    rupiahFormat: NumberFormat,
    onTableSelected: (PosTable) -> Unit,
    modifier: Modifier = Modifier,
    onCloseSession: ((sessionId: String) -> Unit)? = null,
    onMoveSession: ((sessionId: String, toTableId: String) -> Unit)? = null,
    onMergeSession: ((sessionId: String, targetSessionId: String) -> Unit)? = null,
    onSplitSession: ((sessionId: String, tableId: String) -> Unit)? = null,
    onExtendSession: ((sessionId: String, minutes: Int) -> Unit)? = null
) {
    var selectedZone by rememberSaveable { mutableStateOf("ALL") }
    var selectedStatus by rememberSaveable { mutableStateOf("ALL") }
    var inspectedTableId by rememberSaveable { mutableStateOf(selectedTableId) }
    var pendingFloorPicker by rememberSaveable { mutableStateOf<String?>(null) } // "MOVE" | "MERGE" | null

    val zones = remember(tables) {
        tables.mapNotNull { it.section.trim().takeIf(String::isNotBlank) }.distinct().sorted()
    }
    val filteredTables = remember(tables, selectedZone, selectedStatus) {
        tables.filter { t ->
            val zoneOk = selectedZone == "ALL" || t.section.equals(selectedZone, ignoreCase = true)
            val statusOk = when (selectedStatus) {
                "FREE" -> t.status == "available"
                "OCCUPIED" -> t.status == "occupied"
                "SETTLED" -> t.status == "settled"
                else -> true
            }
            zoneOk && statusOk
        }
    }
    val inspectedTable = filteredTables.firstOrNull { it.id == inspectedTableId }
        ?: tables.firstOrNull { it.id == inspectedTableId }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceSm)) {
        Text(
            text = stringResource(R.string.order_table_board_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (isLoading && tables.isEmpty()) {
            Text(
                text = stringResource(R.string.order_table_board_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }

        if (zones.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs),
                verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs)
            ) {
                FilterChip(
                    selected = selectedZone == "ALL",
                    onClick = { selectedZone = "ALL" },
                    label = { Text(stringResource(R.string.pos_floor_zone_all)) },
                    modifier = Modifier.defaultMinSize(minHeight = CassyDimens.TouchTargetMin)
                )
                zones.forEach { zone ->
                    FilterChip(
                        selected = selectedZone.equals(zone, ignoreCase = true),
                        onClick = { selectedZone = zone },
                        label = { Text(zone) },
                        modifier = Modifier.defaultMinSize(minHeight = CassyDimens.TouchTargetMin)
                    )
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs),
            verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs)
        ) {
            listOf(
                "ALL" to stringResource(R.string.pos_floor_filter_all),
                "FREE" to stringResource(R.string.order_table_status_available),
                "OCCUPIED" to stringResource(R.string.order_table_status_occupied),
                "SETTLED" to stringResource(R.string.order_table_status_settled)
            ).forEach { (key, label) ->
                FilterChip(
                    selected = selectedStatus == key,
                    onClick = { selectedStatus = key },
                    label = { Text(label) },
                    modifier = Modifier.defaultMinSize(minHeight = CassyDimens.TouchTargetMin)
                )
            }
        }

        FlowRow(
            modifier = Modifier
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceSm),
            verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceSm)
        ) {
            filteredTables.forEach { table ->
                val hasFloorOps = onCloseSession != null || onMoveSession != null
                val isSelected = if (hasFloorOps) table.id == inspectedTableId else table.id == selectedTableId
                TableTile(
                    table = table,
                    selected = isSelected,
                    rupiahFormat = rupiahFormat,
                    onClick = {
                        if (!hasFloorOps || table.isFree) {
                            onTableSelected(table)
                        } else {
                            inspectedTableId = table.id
                            pendingFloorPicker = null
                        }
                    }
                )
            }
        }

        if (inspectedTable != null && !inspectedTable.isFree && onCloseSession != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            CassyCard(contentPadding = CassyDimens.SpaceMd) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = inspectedTable.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val meta = buildList {
                            if (inspectedTable.section.isNotBlank()) add(inspectedTable.section)
                            if (inspectedTable.capacity > 0) add(stringResource(R.string.tables_capacity_format, inspectedTable.capacity))
                        }.joinToString(" / ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    CassyPrimaryButton(
                        text = stringResource(R.string.pos_floor_btn_open_bill),
                        onClick = { onTableSelected(inspectedTable) }
                    )
                }

                val sessionId = inspectedTable.sessionId
                if (!sessionId.isNullOrBlank()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs),
                        verticalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs)
                    ) {
                        if (inspectedTable.unpaidAmount == 0L) {
                            CassyTonalButton(
                                text = stringResource(R.string.pos_floor_btn_clear_table),
                                icon = Icons.Rounded.CleaningServices,
                                onClick = {
                                    onCloseSession(sessionId)
                                    inspectedTableId = null
                                }
                            )
                        }
                        if (onMoveSession != null) {
                            CassySecondaryButton(
                                text = stringResource(R.string.pos_floor_btn_move),
                                icon = Icons.Rounded.SwapHoriz,
                                onClick = { pendingFloorPicker = if (pendingFloorPicker == "MOVE") null else "MOVE" }
                            )
                        }
                        if (onMergeSession != null) {
                            CassySecondaryButton(
                                text = stringResource(R.string.pos_floor_btn_merge),
                                icon = Icons.AutoMirrored.Rounded.MergeType,
                                onClick = { pendingFloorPicker = if (pendingFloorPicker == "MERGE") null else "MERGE" }
                            )
                        }
                        if (onSplitSession != null && !inspectedTable.mergedIntoTableId.isNullOrBlank()) {
                            CassySecondaryButton(
                                text = stringResource(R.string.pos_floor_btn_split_table),
                                icon = Icons.AutoMirrored.Rounded.CallSplit,
                                onClick = {
                                    onSplitSession(sessionId, inspectedTable.id)
                                    pendingFloorPicker = null
                                }
                            )
                        }
                        if (onExtendSession != null) {
                            CassySecondaryButton(
                                text = "+15m",
                                icon = Icons.Rounded.MoreTime,
                                onClick = { onExtendSession(sessionId, 15) }
                            )
                            CassySecondaryButton(
                                text = "+30m",
                                icon = Icons.Rounded.MoreTime,
                                onClick = { onExtendSession(sessionId, 30) }
                            )
                        }
                    }

                    if (pendingFloorPicker == "MOVE" && onMoveSession != null) {
                        val freeTargets = tables.filter { it.isFree && it.id != inspectedTable.id }
                        Text(
                            text = stringResource(R.string.pos_floor_pick_move_target),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs)) {
                            freeTargets.forEach { target ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        onMoveSession(sessionId, target.id)
                                        pendingFloorPicker = null
                                    },
                                    label = { Text(target.displayName) },
                                    modifier = Modifier.defaultMinSize(minHeight = CassyDimens.TouchTargetMin)
                                )
                            }
                        }
                    } else if (pendingFloorPicker == "MERGE" && onMergeSession != null) {
                        val mergeTargets = tables.filter {
                            it.id != inspectedTable.id && !it.sessionId.isNullOrBlank() && it.sessionId != sessionId
                        }
                        Text(
                            text = stringResource(R.string.pos_floor_pick_merge_target),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(CassyDimens.SpaceXs)) {
                            mergeTargets.forEach { target ->
                                val targetSession = target.sessionId ?: return@forEach
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        onMergeSession(targetSession, sessionId)
                                        pendingFloorPicker = null
                                    },
                                    label = { Text(target.displayName) },
                                    modifier = Modifier.defaultMinSize(minHeight = CassyDimens.TouchTargetMin)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableTile(table: PosTable, selected: Boolean, rupiahFormat: NumberFormat, onClick: () -> Unit) {
    val isExpired = table.timerState.equals("expired", ignoreCase = true)
    val isWarning = table.timerState.equals("warning", ignoreCase = true)
    val container = when {
        isExpired -> statusErrBg()
        table.status == "occupied" -> statusWarnBg()
        table.status == "settled" -> statusOkBg()
        else -> MaterialTheme.colorScheme.surface
    }
    val statusLabel = when {
        isExpired -> stringResource(R.string.pos_floor_timer_expired)
        isWarning -> stringResource(R.string.pos_floor_timer_warning)
        table.status == "occupied" -> stringResource(R.string.order_table_status_occupied)
        table.status == "settled" -> stringResource(R.string.order_table_status_settled)
        else -> stringResource(R.string.order_table_status_available)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(CassyDimens.RadiusCard),
        color = container,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.size(width = 116.dp, height = 96.dp)
    ) {
        Column(modifier = Modifier.padding(CassyDimens.SpaceSm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = table.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (table.capacity > 0) {
                    Text(
                        text = "${table.capacity}p",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(text = statusLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            if (table.unpaidAmount > 0) {
                Text(
                    text = stringResource(R.string.order_table_unpaid, rupiahFormat.format(table.unpaidAmount)),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (!table.mergedIntoTableId.isNullOrBlank()) {
                CassyStatusBadge(
                    text = stringResource(R.string.tables_status_merged),
                    tone = CassyToastTone.INFO
                )
            }
        }
    }
}
