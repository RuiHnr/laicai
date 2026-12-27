package de.laicai.app.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.laicai.app.Online
import de.laicai.app.data.OnlineData
import de.laicai.connect.AccessKey
import de.laicai.connect.Provider
import de.laicai.core.AccountKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WEBSITE = "https://enablebanking.com/cp/applications"

private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

/** One line about the state of the direct connection, for the settings. */
fun OnlineData?.summary(): String = when {
    this == null -> "Not set up"
    connections.isEmpty() -> "No account connected yet"
    connections.any { it.ended } -> connections.filter { it.ended }.joinToString(" and ") { it.provider.label } + " needs a new approval"
    else -> connections.joinToString(" and ") { it.provider.label } + " connected"
}

@Composable
fun OnlineScreen(online: Online, onBack: () -> Unit) {
    val data by online.data.collectAsStateWithLifecycle()
    val working by online.working.collectAsStateWithLifecycle()
    Page {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton("arrow-left", "Back", onBack)
                Text("Direct connection", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
                if (working) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 3.dp)
            }
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
                val d = data
                if (d == null) SetUp(online, !working) else Connected(d, online, !working)
                PageEnd()
            }
        }
    }
}

@Composable
private fun Body(text: String) = Text(text, Modifier.padding(20.dp, 4.dp))

@Composable
private fun SetUp(online: Online, enabled: Boolean) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var id by rememberSaveable { mutableStateOf("") }
    var pem by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val (name, text) = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val name = runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull().orEmpty()
                name to runCatching {
                    resolver.openInputStream(uri)!!.use { input -> ByteArray(MAX_KEY).let { String(it, 0, maxOf(0, input.readUpTo(it))) } }
                }.getOrDefault("")
            }
            // Only the shape is checked here. Whether the key works shows when it is saved.
            if ("PRIVATE KEY-----" in text) {
                pem = text
                problem = null
                if (id.isBlank()) AccessKey.findId(name)?.let { id = it }
            } else problem = "This file isn't the key from Enable Banking. It ends in .pem."
        }
    }
    Body("Enable Banking is a licensed service that reads DKB and PayPal for you. It's free for your own accounts. Your transactions pass through it on their way to this phone.")
    SectionTitle("1. Get your access")
    Body("Sign up on their website and add an application there. Choose Production, let the browser create the key, and enter this as the redirect URL:")
    SettingsItem(Online.RETURN_ADDRESSES[0], "tag", "Tap to copy") {
        scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Return address", Online.RETURN_ADDRESSES[0]).toClipEntry()) }
    }
    Body("If the form refuses it, use ${Online.RETURN_ADDRESSES[1]} instead.")
    Body("The form also asks for privacy and terms pages. For your own use you can enter the same address there.")
    Body("Then choose \"Activate by linking accounts\" and link DKB and PayPal.")
    SettingsItem("Open Enable Banking", "chevron-right", "In your browser") { openPage(context, WEBSITE) }
    SectionTitle("2. Enter it here")
    SettingsItem(if (pem == null) "Choose the key file" else "Key file chosen", if (pem == null) "key" else "check", "Your browser saved it, it ends in .pem") { picker.launch(arrayOf("*/*")) }
    problem?.let { Text(it, Modifier.padding(20.dp, 4.dp), color = MaterialTheme.colorScheme.error) }
    OutlinedTextField(id, { id = it }, Modifier.fillMaxWidth().padding(20.dp, 8.dp), label = { Text("Application ID") }, singleLine = true)
    BigButton("Check and save", "check", { online.setUp(id, pem.orEmpty()) }, enabled = enabled && pem != null && id.isNotBlank())
}

@Composable
private fun Connected(data: OnlineData, online: Online, enabled: Boolean) {
    val context = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    for (p in Provider.entries) {
        val c = data.connections.find { it.provider == p }
        Row(
            Modifier.rowCard().fillMaxWidth().clickable(enabled, onClickLabel = if (c == null) "Connect" else "Renew the approval") { online.connect(p) }.padding(14.dp, 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            AccountLogo(if (p == Provider.PAYPAL) AccountKind.PAYPAL else AccountKind.DKB_GIRO, size = 44.dp, label = null)
            Column(Modifier.weight(1f)) {
                Text(if (c == null) "Connect ${p.label}" else p.label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    when {
                        c == null -> "You approve it at ${p.label}"
                        c.ended -> "The approval has ended. Tap to renew it."
                        else -> "Approved until ${day(c.validUntil).long()}. Tap to renew it."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = if (c?.ended == true) MaterialTheme.colorScheme.error else muted,
                )
            }
            Glyph("chevron-right", tint = muted)
        }
    }
    data.pending?.let { pending ->
        var address by rememberSaveable(pending.state) { mutableStateOf("") }
        SectionTitle("Waiting for ${pending.provider.label}")
        Body("After you approve, your browser may show a page that can't be opened. That's expected. Copy its whole address and paste it here.")
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().padding(20.dp, 8.dp), label = { Text("Address from the browser") }, singleLine = true)
        BigButton("Finish connecting", "check", { online.comeBack(address) }, enabled = enabled && address.isNotBlank())
        if (Build.VERSION.SDK_INT >= 31) SettingsItem("Skip the copying next time", "settings", "Allow the web addresses listed under Laicai") {
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:${context.packageName}"))) }
        }
    }
    if (data.connections.isNotEmpty()) {
        SettingsItem("Refresh now", "refresh", "Banks allow about four updates a day") { if (enabled) online.refresh() }
        Body("Laicai also updates by itself when you open it and the last update is more than eight hours old.")
    }
    SettingsItem("Delete the direct connection", "trash", "Your transactions stay") { deleting = true }
    if (deleting) AlertDialog(
        { deleting = false }, title = { Text("Delete the direct connection?") },
        text = { Text("The key and the approvals are removed from this phone. To connect again you need the key file.") },
        confirmButton = { TextButton({ deleting = false; online.delete() }) { Text("Delete") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
    )
}

private const val MAX_KEY = 32 * 1024

private fun java.io.InputStream.readUpTo(buffer: ByteArray): Int {
    var n = 0
    while (n < buffer.size) {
        val read = read(buffer, n, buffer.size - n)
        if (read < 0) break
        n += read
    }
    return n
}

/** Opens a page in the browser, where the address bar shows whose page it is. */
fun openPage(context: android.content.Context, url: String): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }.isSuccess
