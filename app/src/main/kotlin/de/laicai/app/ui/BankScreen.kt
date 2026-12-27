package de.laicai.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.laicai.app.BankStep
import de.laicai.app.DirectBanks
import de.laicai.app.data.BankData
import de.laicai.app.data.ago
import de.laicai.core.Bank
import de.laicai.core.BankBrand
import de.laicai.core.search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One line about the banks read over FinTS, for the settings. */
fun BankData.summary(isReady: Boolean = true): String = when {
    !isReady -> "Doesn't work yet"
    links.isEmpty() -> "Not connected yet"
    links.any { it.loginGone } -> links.filter { it.loginGone }.joinToString(" and ") { it.name } + " needs your login again"
    else -> links.joinToString(" and ") { it.name } + " connected"
}

/** Connects banks that this phone reads by itself. [unlock] asks for your fingerprint or PIN first. */
@Composable
fun BankScreen(banks: DirectBanks, phoneHasLock: Boolean, unlock: (String, () -> Unit) -> Unit, onBack: () -> Unit) {
    val data by banks.data.collectAsStateWithLifecycle()
    val brand = banks.connection.brand
    val known by produceState(emptyList<Bank>()) { value = withContext(Dispatchers.IO) { banks.connection.banks() } }
    var adding by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<BankData.Link?>(null) }
    Page {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton("arrow-left", "Back", onBack)
                Text(brand.label, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
                for (link in data.links) LinkRow(link, brand, onDelete = { deleting = link }) {
                    if (link.loginGone) { chosen = link.code; adding = true } else unlock("Unlock your login") { banks.refresh(link.code) }
                }
                if (data.links.isNotEmpty()) Note("Updating needs your fingerprint, and sometimes an approval in the bank's app. That's why it only happens when you ask for it.")
                if (!banks.connection.isReady) {
                SectionTitle("Doesn't work yet")
                Note("Laicai still needs a registration number from the German banks before it can connect to a ${brand.label} account. It's on its way and comes with an update of the app.")
            } else if (!phoneHasLock) Note("Set up a screen lock on your phone first. It protects your bank login.")
                else if (data.links.isEmpty() || adding) {
                    val bank = known.find { it.code == chosen } ?: known.singleOrNull()
                    if (bank == null) BankSearch(known) { chosen = it.code }
                    else LoginForm(bank, onChange = { chosen = null }.takeIf { known.size > 1 }) { user, password ->
                        unlock("Protect your login") {
                            banks.connect(bank, user, password)
                            adding = false
                            chosen = null
                        }
                    }
                } else if (known.size > 1) SettingsItem("Connect another ${brand.label}", "plus", "With its own login") { adding = true }
                PageEnd()
            }
        }
    }
    deleting?.let { link ->
        AlertDialog(
            { deleting = null }, title = { Text("Disconnect ${link.name}?") },
            text = { Text("Your login is removed from this phone. Your transactions stay.") },
            confirmButton = { TextButton({ deleting = null; banks.delete(link.code) }) { Text("Disconnect") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(20.dp, 4.dp))

@Composable
private fun LinkRow(link: BankData.Link, brand: BankBrand, onDelete: () -> Unit, onOpen: () -> Unit) = Row(
    Modifier.rowCard().fillMaxWidth().clickable(onClickLabel = if (link.loginGone) "Enter the login again" else "Update", onClick = onOpen).padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    BankLogo(brand, size = 44.dp, label = null)
    Column(Modifier.weight(1f)) {
        Text(link.name, style = MaterialTheme.typography.bodyLarge)
        Text(
            when {
                link.loginGone -> "Tap to enter your login again"
                link.readAt == 0L -> "Not read yet. Tap to try again."
                else -> "Updated ${ago(link.readAt)}. Tap to update."
            },
            style = MaterialTheme.typography.bodyMedium, color = if (link.loginGone) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    GlyphButton("trash", "Disconnect ${link.name}", onDelete)
}

@Composable
private fun BankSearch(known: List<Bank>, onChoose: (Bank) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(known, query) { known.search(query) }
    SectionTitle("Which Sparkasse is yours?")
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(20.dp, 8.dp), label = { Text("City, name or IBAN") }, singleLine = true)
    if (query.isNotBlank() && found.isEmpty() && known.isNotEmpty()) Note("No Sparkasse fits. Try only the city, or your IBAN.")
    for (bank in found.take(MOST_SHOWN)) SettingsItem(bank.name, "chevron-right", "${bank.city}, bank code ${bank.code}") { onChoose(bank) }
    if (found.size > MOST_SHOWN) Note("${found.size - MOST_SHOWN} more. Type a little more to narrow it down.")
}

@Composable
private fun LoginForm(bank: Bank, onChange: (() -> Unit)?, onDone: (String, String) -> Unit) {
    // Never saved with the screen, so the password doesn't end up in Android's memory of it.
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    SectionTitle(bank.name)
    Note("Use your login for online banking. It's stored encrypted behind your fingerprint and only ever sent to your bank. Laicai can read your accounts, but not send money.")
    val field = Modifier.fillMaxWidth().padding(20.dp, 4.dp)
    OutlinedTextField(user, { user = it }, field, label = { Text("User name") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
    Secret(if (bank.brand == BankBrand.SPARKASSE) "Online banking PIN" else "Password", password, field) { password = it }
    BigButton("Connect", "check", { onDone(user, password) }, enabled = user.isNotBlank() && password.isNotEmpty())
    if (onChange != null) SettingsItem("Choose another Sparkasse", "arrow-left", "Back to the search", onClick = onChange)
}

/** Shown on top of everything while a bank is read. */
@Composable
fun BankDialog(step: BankStep, banks: DirectBanks) {
    var text by remember(step) { mutableStateOf("") }
    val bank = step.bank
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                when (step) {
                    is BankStep.Talking -> "Talking to ${bank.name}"
                    is BankStep.Approve -> "Approve in the ${bank.approvalApp}"
                    is BankStep.Tan -> "Enter the TAN"
                    is BankStep.Device -> "Which one do you use?"
                },
            )
        },
        text = {
            when (step) {
                is BankStep.Talking, is BankStep.Approve -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(if (step is BankStep.Talking) "This takes a moment." else "Open the ${bank.approvalApp} and approve the request, then come back here. ${bank.name} may ask more than once.")
                }
                is BankStep.Tan -> Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    Text(step.instructions.ifEmpty { "${bank.name} wants a TAN." })
                    val picture = remember(step) { step.image?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }
                    // On white, because TAN generators can't read a code on a dark background.
                    if (picture != null) Image(picture, "Code for your TAN generator", Modifier.align(Alignment.CenterHorizontally).background(Color.White).padding(12.dp).size(200.dp))
                    OutlinedTextField(text, { text = it }, label = { Text("TAN") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Number))
                }
                is BankStep.Device -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (name in step.names) Text(name, Modifier.fillMaxWidth().clickable { banks.answer(name) }.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = { if (step is BankStep.Tan) TextButton({ banks.answer(text.trim()) }, enabled = text.isNotBlank()) { Text("Send") } },
        dismissButton = { TextButton(banks::cancel) { Text("Cancel") } },
    )
}

private const val MOST_SHOWN = 12
