package de.laicai.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.laicai.app.AppModel
import de.laicai.app.BuildConfig
import de.laicai.app.Shown
import de.laicai.core.Money
import java.time.LocalDate

@Composable
fun SettingsScreen(
    shown: Shown, model: AppModel, padding: PaddingValues, hasLogin: Boolean, phoneHasLock: Boolean,
    onImport: () -> Unit, onSetLimit: () -> Unit, onConnect: () -> Unit, unlock: (String, () -> Unit) -> Unit,
) {
    val backup = rememberBackup(model)
    var loginOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
        SectionTitle("Budget")
        Item("Monthly limit", shown.ledger.monthlyLimit?.let { Money.format(it) } ?: "Not set", onClick = onSetLimit)

        SectionTitle("Transactions")
        Item("Import CSV files", "From DKB's web banking or PayPal's website", onClick = onImport)
        if (model.canConnect) {
            if (hasLogin) {
                Item("Refresh from DKB", "You approve it in the DKB app", onClick = onConnect)
                Item("Delete the DKB login", "Removes it from this phone. Your transactions stay.") { model.deleteLogin() }
            } else {
                Item("Connect to DKB", if (phoneHasLock) "Needs the FinTS registration number" else "Set up a screen lock on your phone first") { if (phoneHasLock) loginOpen = true }
            }
        }

        SectionTitle("Backup")
        Item("Save a backup", "One password-protected file with everything", onClick = backup.save)
        Item("Restore a backup", "Replaces what is in the app now", onClick = backup.restore)

        SectionTitle("Privacy")
        Text(
            if (model.canConnect) "Your data is stored encrypted on this phone. This version has internet access, which it uses only to talk to DKB when you refresh."
            else "Your data is stored encrypted on this phone. This version has no internet access, so nothing can leave it unless you save a backup.",
            Modifier.padding(20.dp, 4.dp),
        )
        if (!phoneHasLock) Text("Your phone has no screen lock, so the app can't lock itself either.", Modifier.padding(20.dp, 4.dp), color = MaterialTheme.colorScheme.error)
        Text("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(20.dp, 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (loginOpen) LoginDialog({ loginOpen = false }) { user, password, product ->
        loginOpen = false
        unlock("Protect your DKB login") { model.saveLogin(user, password, product) }
    }
}

@Composable
private fun Item(title: String, detail: String, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(20.dp, 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

@Composable
fun LimitDialog(current: Long?, onClose: () -> Unit, onSave: (Long?) -> Unit) {
    var text by remember { mutableStateOf(current?.let { Money.format(it).removeSuffix("\u00a0€") } ?: "") }
    val cents = Money.parse(text)
    val valid = text.isBlank() || (cents != null && cents > 0)
    AlertDialog(
        onClose, title = { Text("Monthly limit") },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text("Amount in €") }, singleLine = true, isError = !valid,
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
private fun LoginDialog(onClose: () -> Unit, onDone: (String, String, String) -> Unit) {
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var product by remember { mutableStateOf("") }
    AlertDialog(
        onClose, title = { Text("Connect to DKB") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Use your DKB web banking login. It's stored encrypted behind your fingerprint, and the app can only read, not send money.")
                OutlinedTextField(user, { user = it }, label = { Text("DKB user name") }, singleLine = true)
                Secret("DKB password", password) { password = it }
                OutlinedTextField(product, { product = it }, label = { Text("FinTS registration number") }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ onDone(user, password, product) }, enabled = user.isNotBlank() && password.isNotEmpty() && product.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun Secret(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
)
