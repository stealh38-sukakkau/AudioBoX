package com.audiobox.player.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.audiobox.player.data.AtmospherePreset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AtmosphereSheet(selected: AtmospherePreset, onSelect: (AtmospherePreset) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text("Simulated Atmosphere", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            AtmosphereOptions(selected) { onSelect(it); onDismiss() }
        }
    }
}

@Composable
fun AtmosphereOptions(selected: AtmospherePreset, onSelect: (AtmospherePreset) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
            AtmospherePreset.entries.forEach { preset ->
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(preset) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(preset.label, style = MaterialTheme.typography.titleMedium)
                        Text(preset.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (preset == selected) Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
                }
            }
    }
}
