package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ItineraryStop

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditStopDialog(
    stop: ItineraryStop,
    onDismiss: () -> Unit,
    onSave: (notes: String, dayLabel: String) -> Unit
) {
    var notes by remember(stop.id) { mutableStateOf(stop.notes) }
    var selectedDay by remember(stop.id) { mutableStateOf(stop.dayLabel.ifBlank { "Day 1" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stop.name,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.day_label),
                    style = MaterialTheme.typography.titleSmall
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ItineraryStop.TRIP_DAY_OPTIONS.forEach { dayOption ->
                        FilterChip(
                            selected = selectedDay == dayOption,
                            onClick = { selectedDay = dayOption },
                            label = { Text(dayOption) }
                        )
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { if (it.length <= 500) notes = it },
                    label = { Text(stringResource(R.string.notes_label)) },
                    placeholder = { Text(stringResource(R.string.notes_hint)) },
                    supportingText = { Text("${notes.length}/500") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_stop_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(notes, selectedDay) },
                modifier = Modifier.testTag("edit_stop_save_button")
            ) {
                Text(stringResource(R.string.save_changes))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("edit_stop_cancel_button")
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
