package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.model.VaultFilter
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.ObsidianElevated
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Midnight at the start of the day [daysAgo] days back, on the phone's own clock. */
private fun dayStart(daysAgo: Int): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    add(Calendar.DAY_OF_YEAR, -daysAgo)
}.timeInMillis

/** The date picker answers in UTC; this is the same calendar day here, [plusDays] later. */
private fun localDay(utcMillis: Long, plusDays: Int): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
        add(Calendar.DAY_OF_YEAR, plusDays)
    }.timeInMillis
}

/** Rows of date and lens choices above the grid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VaultSearchBar(filter: VaultFilter, focals: List<Int>, onChange: (VaultFilter) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val today = dayStart(0)
    val week = dayStart(6)
    val month = dayStart(29)
    // A picked day has an end; the quick choices run up to now
    val picked = filter.from != null && filter.until != null

    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        ChipRow {
            Chip("Any date", filter.from == null) { onChange(filter.copy(from = null, until = null)) }
            for ((name, start) in listOf("Today" to today, "7 days" to week, "30 days" to month)) {
                Chip(name, !picked && filter.from == start) { onChange(filter.copy(from = start, until = null)) }
            }
            val day = if (picked) SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(filter.from!!)) else "Pick date"
            Chip(day, picked) { picking = true }
        }
        ChipRow {
            Chip("Any lens", filter.focal == null) { onChange(filter.copy(focal = null)) }
            focals.forEach { focal ->
                Chip("${focal}mm", filter.focal == focal) { onChange(filter.copy(focal = focal)) }
            }
        }
    }

    if (picking) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    state.selectedDateMillis?.let { onChange(filter.copy(from = localDay(it, 0), until = localDay(it, 1))) }
                }) { Text("Show") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
    ) { content() }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) LumaGoldBright else IvoryWhite,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) LumaGoldSoft else ObsidianElevated)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
