package com.sellerorders.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.sellerorders.app.api.Marketplace
import com.sellerorders.app.api.Region
import com.sellerorders.app.api.SpApiConfig
import com.sellerorders.app.data.AppSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initial: AppSettings?,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onSave: (AppSettings) -> Unit,
) {
    val start = initial ?: AppSettings(
        SpApiConfig("", "", "", Region.EU, listOf(Marketplace.DE.id)), demoMode = false,
    )
    var clientId by remember { mutableStateOf(start.api.clientId) }
    var clientSecret by remember { mutableStateOf(start.api.clientSecret) }
    var refreshToken by remember { mutableStateOf(start.api.refreshToken) }
    var region by remember { mutableStateOf(start.api.region) }
    var marketplaces by remember { mutableStateOf(start.api.marketplaceIds.toSet()) }
    var daysBack by remember { mutableStateOf(start.api.daysBack.toString()) }
    var onlyMfn by remember { mutableStateOf(start.api.onlyMerchantFulfilled) }
    var includePending by remember { mutableStateOf(start.api.includePending) }
    var requestPii by remember { mutableStateOf(start.api.requestPii) }
    var demo by remember { mutableStateOf(start.demoMode) }
    var showSecrets by remember { mutableStateOf(false) }

    val config = SpApiConfig(
        clientId, clientSecret, refreshToken, region,
        Marketplace.distinctById().filter { it.id in marketplaces }.map { it.id },
        daysBack.toIntOrNull()?.coerceIn(1, 90) ?: 30, onlyMfn, includePending, requestPii,
    )
    val canSave = demo || config.isComplete

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    if (canGoBack) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Die Zugangsdaten bekommst du im Seller Central unter Apps und Dienste → Apps entwickeln. " +
                    "Sie werden verschlüsselt nur auf diesem Handy gespeichert.",
                style = MaterialTheme.typography.bodyMedium,
            )

            ToggleRow("Demo-Modus (Beispieldaten, ohne Amazon-Zugang)", demo) { demo = it }

            Text("Amazon-Zugang (LWA)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val transformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation()
            OutlinedTextField(clientId, { clientId = it }, label = { Text("LWA Client-ID (amzn1.application-oa2-client…)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(clientSecret, { clientSecret = it }, label = { Text("LWA Client-Secret") },
                singleLine = true, visualTransformation = transformation,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(refreshToken, { refreshToken = it }, label = { Text("Refresh-Token (Atzr|…)") },
                singleLine = true, visualTransformation = transformation,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            ToggleRow("Geheime Werte anzeigen", showSecrets) { showSecrets = it }

            Text("Region", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Region.entries.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = region == r, onClick = {
                        region = r
                        marketplaces = marketplaces.filter { id -> Marketplace.distinctById().any { it.id == id && it.region == r } }.toSet()
                    })
                    Text(r.label)
                }
            }

            Text("Marktplätze", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Marketplace.distinctById().filter { it.region == region }.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = m.id in marketplaces, onCheckedChange = { on ->
                        marketplaces = if (on) marketplaces + m.id else marketplaces - m.id
                    })
                    Text(m.label)
                }
            }

            Text("Filter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(daysBack, { daysBack = it.filter(Char::isDigit).take(2) },
                label = { Text("Bestellungen der letzten … Tage (1–90)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            ToggleRow("Nur selbst versendete Bestellungen (FBM)", onlyMfn) { onlyMfn = it }
            ToggleRow("Auch noch nicht bezahlte Bestellungen (Ausstehend)", includePending) { includePending = it }
            ToggleRow("Käufer- und Adressdaten laden", requestPii) { requestPii = it }
            Text(
                "Adressdaten liefert Amazon nur, wenn deine App die Rolle „Direct-to-Consumer Shipping (Restricted)“ hat.",
                style = MaterialTheme.typography.bodySmall,
            )

            Button(
                onClick = { onSave(AppSettings(config, demo)) },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Speichern & laden") }
            if (!canSave) {
                Text("Bitte Client-ID, Client-Secret, Refresh-Token und mindestens einen Marktplatz angeben " +
                    "oder den Demo-Modus einschalten.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
