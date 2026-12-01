package com.example.meshviability.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.ui.DISTANCE_LABEL
import com.example.meshviability.ui.DistanceUi

// distancia entre nodos con su unidad (m o km); la usan Predicción y Medición
@Composable
fun DistanceField(
    state: DistanceUi,
    onTextChange: (String) -> Unit,
    onUnitChange: (DistanceUnit) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = state.text,
            onValueChange = onTextChange,
            modifier = Modifier.weight(1f),
            label = { Text(DISTANCE_LABEL, maxLines = 1) },
            suffix = { Text(state.unit.symbol) },
            isError = state.isError,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            supportingText = { Text(state.supportingText) },
        )
        Column(Modifier.padding(top = 4.dp)) {
            Text("Unidad", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DistanceUnit.entries.forEach { unit ->
                    FilterChip(
                        selected = unit == state.unit,
                        onClick = { onUnitChange(unit) },
                        label = { Text(unit.symbol) },
                    )
                }
            }
        }
    }
}
