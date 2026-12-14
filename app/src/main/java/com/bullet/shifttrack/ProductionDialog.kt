package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.ProductionEntity

@Composable
fun ProductionDialog(
    onDismiss: () -> Unit,
    initial: ProductionEntity? = null,
    onSave: (Double, Double, Double, Int, Int, String, Double?) -> Unit
) {
    var width by remember { mutableStateOf(initial?.widthMm?.toString() ?: "") }
    var height by remember { mutableStateOf(initial?.heightMm?.toString() ?: "") }
    var thickness by remember { mutableStateOf(initial?.thicknessMm?.toString() ?: "6") }
    var quantity by remember { mutableStateOf(initial?.quantity?.toString() ?: "1") }
    var workers by remember { mutableStateOf(initial?.workers?.toString() ?: "2") }
    var handling by remember { mutableStateOf(initial?.handling ?: "MANUAL") }

    var areaOnly by remember { mutableStateOf(initial?.areaOverride != null) }
    var areaText by remember { mutableStateOf(initial?.areaOverride?.toString() ?: "") }
    val area = areaText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val w = width.replace(',', '.').toDoubleOrNull() ?: 0.0
    val h = height.replace(',', '.').toDoubleOrNull() ?: 0.0
    val t = thickness.replace(',', '.').toDoubleOrNull() ?: 0.0
    val q = quantity.toIntOrNull() ?: 0
    val n = workers.toIntOrNull() ?: 0

    val valid = if(areaOnly) area.isFinite() && area > 0 else
        w.isFinite() && h.isFinite() && t.isFinite() &&
        w > 0 && h > 0 && t > 0 && q > 0 && n > 0

    val singleArea = w * h / 1000000.0
    val singleMass = singleArea * t * 2.5

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Glass Production") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected=areaOnly,onClick={areaOnly=!areaOnly},label={Text("Area only")})
                if(areaOnly) NumberField("Total area (m²)",areaText){areaText=it}
                if(!areaOnly) {
                NumberField("Width (mm)", width) { width = it }
                NumberField("Height (mm)", height) { height = it }
                NumberField("Thickness (mm)", thickness) {
                    thickness = it
                }
                NumberField("Quantity", quantity) { quantity = it }
                NumberField("Workers", workers) { workers = it }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = handling == "MANUAL",
                        onClick = { handling = "MANUAL" },
                        label = { Text("Manual") }
                    )

                    FilterChip(
                        selected = handling == "CRANE",
                        onClick = { handling = "CRANE" },
                        label = { Text("Crane") }
                    )
                }

                }
                HorizontalDivider()
                if(areaOnly) Text("Area only: quantity and mass unknown") else {

                Text("Single sheet: %.2f kg".format(singleMass))
                Text("Total area: %.2f m²".format(singleArea * q))
                Text("Total mass: %.2f kg".format(singleMass * q))

                if (n > 0 && handling == "MANUAL") {
                    Text(
                        "Nominal share per worker: %.2f kg"
                            .format(singleMass / n)
                    )
                }

                Text("Estimated mass. Actual handling forces may differ.")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { if(areaOnly) onSave(0.0,0.0,0.0,0,2,handling,area) else onSave(w,h,t,q,n,handling,null) }
            ) {
                Text("Save Production")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun NumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
