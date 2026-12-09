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
import com.sellerorders.app.mail.MailConfig
import com.sellerorders.app.mail.MailProvider
import com.sellerorders.app.plenty.PlentyConfig
import com.sellerorders.app.plenty.formatStatus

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
    val m0 = start.mail
    var mailEnabled by remember { mutableStateOf(m0.enabled) }
    var provider by remember {
        mutableStateOf(MailProvider.entries.firstOrNull { it.imapHost.isNotEmpty() && it.imapHost == m0.imapHost }
            ?: if (m0.imapHost.isBlank()) MailProvider.GMAIL else MailProvider.OTHER)
    }
    var imapHost by remember { mutableStateOf(m0.imapHost.ifBlank { provider.imapHost }) }
    var imapPort by remember { mutableStateOf(m0.imapPort.toString()) }
    var smtpHost by remember { mutableStateOf(m0.smtpHost.ifBlank { provider.smtpHost }) }
    var smtpPort by remember { mutableStateOf(m0.smtpPort.toString()) }
    var mailUser by remember { mutableStateOf(m0.username) }
    var mailPassword by remember { mutableStateOf(m0.password) }
    var mailFrom by remember { mutableStateOf(m0.fromAddress) }
    var mailFolder by remember { mutableStateOf(m0.folder) }
    var providerMenu by remember { mutableStateOf(false) }
    var showServer by remember { mutableStateOf(false) }
    var sellerId by remember { mutableStateOf(start.sellerId) }
    val p0 = start.plenty
    var plentyUrl by remember { mutableStateOf(p0.baseUrl) }
    var plentyUser by remember { mutableStateOf(p0.username) }
    var plentyPassword by remember { mutableStateOf(p0.password) }
    var cancelStatus by remember { mutableStateOf(formatStatus(p0.cancelStatus)) }
    var checkStatus by remember { mutableStateOf(formatStatus(p0.addressCheckStatus)) }
    var releaseStatus by remember { mutableStateOf(formatStatus(p0.releaseStatus)) }
    var shippedStatus by remember { mutableStateOf(formatStatus(p0.shippedStatus)) }
    var giftStatus by remember { mutableStateOf(formatStatus(p0.giftCardStatus)) }

    val config = SpApiConfig(
        clientId, clientSecret, refreshToken, region,
        Marketplace.distinctById().filter { it.id in marketplaces }.map { it.id },
        daysBack.toIntOrNull()?.coerceIn(1, 90) ?: 30, onlyMfn, includePending, requestPii,
    )
    val mailConfig = MailConfig(
        enabled = mailEnabled,
        imapHost = imapHost.trim(),
        imapPort = imapPort.toIntOrNull() ?: 993,
        smtpHost = smtpHost.trim(),
        smtpPort = smtpPort.toIntOrNull() ?: 465,
        username = mailUser.trim(),
        password = mailPassword,
        fromAddress = mailFrom.trim(),
        folder = mailFolder.trim().ifBlank { "INBOX" },
        daysBack = config.daysBack,
    )
    val plentyConfig = PlentyConfig(
        baseUrl = plentyUrl.trim(),
        username = plentyUser.trim(),
        password = plentyPassword,
        cancelStatus = cancelStatus.replace(',', '.').toDoubleOrNull() ?: 8.0,
        addressCheckStatus = checkStatus.replace(',', '.').toDoubleOrNull() ?: 2.0,
        releaseStatus = releaseStatus.replace(',', '.').toDoubleOrNull() ?: 5.0,
        shippedStatus = shippedStatus.replace(',', '.').toDoubleOrNull() ?: 7.0,
        giftCardStatus = giftStatus.replace(',', '.').toDoubleOrNull() ?: 4.1,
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
            OutlinedTextField(sellerId, { sellerId = it.trim() }, label = { Text("Händler-ID / Seller ID (für Stornierungen)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Steht im Seller Central unter Einstellungen → Kontoinformationen → Ihre Händlerkennung (Händler-Token).",
                style = MaterialTheme.typography.bodySmall)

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

            Text("Käufernachrichten (E-Mail)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Amazon schickt Käufernachrichten als E-Mail an deine im Seller Central hinterlegte Adresse. " +
                    "Die App liest sie aus diesem Postfach und sendet Antworten darüber.",
                style = MaterialTheme.typography.bodySmall,
            )
            ToggleRow("Käufernachrichten aus E-Mail-Postfach laden", mailEnabled) { mailEnabled = it }
            if (mailEnabled) {
                ExposedDropdownMenuBox(expanded = providerMenu, onExpandedChange = { providerMenu = it }) {
                    OutlinedTextField(
                        value = provider.label, onValueChange = {}, readOnly = true,
                        label = { Text("Anbieter") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenu) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                        MailProvider.entries.forEach { p ->
                            DropdownMenuItem(text = { Text(p.label) }, onClick = {
                                provider = p
                                providerMenu = false
                                if (p != MailProvider.OTHER) {
                                    imapHost = p.imapHost; imapPort = "993"
                                    smtpHost = p.smtpHost; smtpPort = p.smtpPort.toString()
                                }
                            })
                        }
                    }
                }
                if (provider.hint.isNotBlank()) Text(provider.hint, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(mailUser, { mailUser = it }, label = { Text("E-Mail-Adresse / Benutzername") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(mailPassword, { mailPassword = it },
                    label = { Text(if (provider == MailProvider.GMAIL) "App-Passwort (16 Zeichen)" else "Passwort") },
                    singleLine = true, visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(mailFrom, { mailFrom = it },
                    label = { Text("Absenderadresse für Antworten (leer = wie oben)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth())
                Text(
                    "Wichtig: Diese Adresse muss im Seller Central unter Einstellungen → Benachrichtigungen → " +
                        "Nachrichten → Genehmigte Absender eingetragen sein, sonst verwirft Amazon die Antwort.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (provider != MailProvider.OTHER) ToggleRow("Server-Einstellungen anzeigen", showServer) { showServer = it }
                if (provider == MailProvider.OTHER || showServer) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(imapHost, { imapHost = it }, label = { Text("IMAP-Server") },
                            singleLine = true, modifier = Modifier.weight(2f))
                        OutlinedTextField(imapPort, { imapPort = it.filter(Char::isDigit).take(5) }, label = { Text("Port") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(smtpHost, { smtpHost = it }, label = { Text("SMTP-Server") },
                            singleLine = true, modifier = Modifier.weight(2f))
                        OutlinedTextField(smtpPort, { smtpPort = it.filter(Char::isDigit).take(5) }, label = { Text("Port (465/587)") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(mailFolder, { mailFolder = it }, label = { Text("Ordner (Standard: INBOX)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }

            Text("Plentymarkets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Für Stornierungen (Status ${formatStatus(plentyConfig.cancelStatus)}) und die DHL-Adresskorrektur. " +
                    "Am besten einen eigenen Benutzer mit REST-API-Rechten anlegen.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(plentyUrl, { plentyUrl = it.trim() }, label = { Text("System-URL (z. B. https://p12345.my.plentysystems.com)") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(plentyUser, { plentyUser = it }, label = { Text("Benutzername") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(plentyPassword, { plentyPassword = it }, label = { Text("Passwort") },
                singleLine = true, visualTransformation = transformation,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(checkStatus, { checkStatus = it }, label = { Text("Adresse prüfen bei") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(releaseStatus, { releaseStatus = it }, label = { Text("Danach Status") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(cancelStatus, { cancelStatus = it }, label = { Text("Storno-Status") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(shippedStatus, { shippedStatus = it }, label = { Text("Warenausgang gebucht") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(giftStatus, { giftStatus = it }, label = { Text("Mit Geschenkkarte") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }

            Button(
                onClick = { onSave(AppSettings(config, demo, mailConfig, plentyConfig, sellerId.trim())) },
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
