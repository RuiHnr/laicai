package de.laicai.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.laicai.app.AppModel
import de.laicai.app.BuildConfig
import de.laicai.app.Shown
import de.laicai.app.data.ago
import de.laicai.core.Account
import de.laicai.core.Money
import de.laicai.core.nameOf
import de.laicai.core.shopCategories
import java.time.LocalDate

@Composable
fun SettingsScreen(
    shown: Shown, model: AppModel, padding: PaddingValues, phoneHasLock: Boolean,
    onImport: () -> Unit, onCategories: () -> Unit, onRules: () -> Unit, onNames: () -> Unit, onSetLimit: () -> Unit, onAccount: (Account) -> Unit, onlineState: String, onOnline: () -> Unit, banksState: String, onBanks: () -> Unit,
) {
    val backup = rememberBackup(model)
    val saved by model.backup.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    OnTapAgain { scroll.animateScrollTo(0) }
    Page(bottom = padding.calculateBottomPadding()) { Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(padding)) {
        ScreenTitle("Settings")
        SettingsItem("Monthly limit", "lantern", shown.ledger.monthlyLimit?.let { Money.format(it) } ?: "Not set", onClick = onSetLimit)

        SettingsItem("Categories", "palette", "Names, order, subcategories and looks", onClick = onCategories)
        val rules = remember(shown) { shown.overview.shopCategories().size + shown.ledger.let { it.categoryRules.size + it.mergeRules.size } }
        SettingsItem("Rules", "repeat", if (rules == 0) "Categorize and merge by themselves" else if (rules == 1) "1 rule" else "$rules rules", onClick = onRules)
        val renamed = shown.ledger.merchantNames.values.distinct().size
        SettingsItem("Names", "pencil", if (renamed == 0) "Rename shops and people" else "$renamed renamed", onClick = onNames)

        val accounts = shown.ledger.accounts
        if (accounts.isNotEmpty()) SectionTitle("Accounts")
        if (accounts.isNotEmpty()) ReorderGrid(accounts, 1, 73.dp, model::orderAccounts, last = null) { a ->
            Row(Modifier.rowCard().fillMaxSize().padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                AccountLogo(a.kind, size = 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(accounts.nameOf(a), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    a.iban?.let { Text(it.chunked(4).joinToString(" "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                GlyphButton("pencil", "Rename ${accounts.nameOf(a)}", { onAccount(a) })
            }
        }

        SectionTitle("Transactions")
        SettingsItem("Import CSV files", "file-import", "From DKB or PayPal", onClick = onImport)
        if (model.online != null) SettingsItem("DKB and PayPal, directly", "refresh", onlineState, onClick = onOnline)
        model.banks?.let { SettingsItem("${it.connection.brand.label}, directly", "refresh", banksState, onClick = onBanks) }

        SectionTitle("Backup")
        SettingsItem("Save a backup", "database-export", if (saved.savedAt == 0L) "None saved yet. One password-protected file" else "Last saved ${ago(saved.savedAt)}", onClick = backup.save)
        SettingsItem("Restore a backup", "database-import", "Replaces what is in the app now", onClick = backup.restore)

        SectionTitle("Privacy")
        Text(
            if (model.online != null) "Your data is stored encrypted on this phone. This version has internet access, which it uses only to read your accounts: a Sparkasse directly, DKB and PayPal through Enable Banking."
            else if (model.banks != null) "Your data is stored encrypted on this phone. This version has internet access, which it uses only to talk to DKB when you refresh."
            else "Your data is stored encrypted on this phone. This version has no internet access, so nothing can leave it unless you save a backup.",
            Modifier.padding(20.dp, 4.dp),
        )
        if (!phoneHasLock) Text("Your phone has no screen lock, so the app can't lock itself either.", Modifier.padding(20.dp, 4.dp), color = MaterialTheme.colorScheme.error)
        Text("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(20.dp, 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PageEnd()
    } }
}

@Composable
fun SettingsItem(title: String, icon: String, detail: String, onClick: () -> Unit) =
    Row(Modifier.rowCard().fillMaxWidth().clickable(onClick = onClick).padding(14.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Badge(icon, MaterialTheme.colorScheme.background)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Glyph("chevron-right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

@Composable
fun LimitDialog(current: Long?, onClose: () -> Unit, onSave: (Long?) -> Unit) {
    val before = current?.let { Money.format(it).removeSuffix("\u00a0€") }.orEmpty()
    // Everything is selected, so typing replaces it.
    var text by remember { mutableStateOf(TextFieldValue(before, TextRange(0, before.length))) }
    val cents = Money.parse(text.text)
    val valid = text.text.isBlank() || (cents != null && cents > 0)
    AlertDialog(
        onClose, title = { Text("Monthly limit") },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.focusFirst(), label = { Text("Amount in €") }, singleLine = true, isError = !valid,
                supportingText = { Text("Fixed costs don't count. Leave it empty for no limit.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton({ onSave(cents); onClose() }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

class BackupActions(val save: () -> Unit, val restore: () -> Unit)

/** Asks for the password first, then for the file, so a chosen file is never left empty. */
@Composable
fun rememberBackup(model: AppModel): BackupActions {
    var asking by remember { mutableStateOf<Boolean?>(null) }
    var password by remember { mutableStateOf("") }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) model.exportBackup(uri, password)
        password = ""
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) model.restoreBackup(uri, password)
        password = ""
    }
    asking?.let { saving ->
        PasswordDialog(saving, { asking = null }) {
            password = it
            asking = null
            if (saving) create.launch("laicai-${LocalDate.now()}.laicai") else open.launch(arrayOf("*/*"))
        }
    }
    return BackupActions({ asking = true }, { asking = false })
}

@Composable
private fun PasswordDialog(saving: Boolean, onClose: () -> Unit, onDone: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val valid = if (saving) password.length >= 8 && password == again else password.isNotEmpty()
    AlertDialog(
        onClose, title = { Text(if (saving) "Choose a backup password" else "Backup password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (saving) Text("Without this password the backup can't be opened by anyone, including you.")
                Secret("Password", password) { password = it }
                if (saving) Secret("Repeat it", again) { again = it }
                if (saving && password.isNotEmpty() && password.length < 8) Text("Use at least 8 characters.", color = MaterialTheme.colorScheme.error)
                else if (saving && again.isNotEmpty() && password != again) Text("The two don't match.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton({ onDone(password) }, enabled = valid) { Text(if (saving) "Choose where to save" else "Choose the file") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun Secret(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, modifier, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
)
