@file:Suppress("DEPRECATION")
package com.vault.app

import android.content.ClipData
import android.content.ClipboardManager
import android.hardware.fingerprint.FingerprintManager
import android.os.*
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.security.SecureRandom
import java.util.Collections
import java.util.UUID

private val templates = mapOf(
    "Login" to "Username,*Password,Website,Notes",
    "Card" to "Cardholder,*Card number,Expiry,*CVV,*Card PIN",
    "Bank" to "Bank name,Account holder,*Account number,IFSC/SWIFT,*Net banking password,*UPI PIN",
    "Identity" to "Full name,*ID number,Date of birth,Expiry",
    "Wi-Fi" to "Network name,*Password",
    "Secure note" to "Note",
    "Custom" to "")
private val charSets = listOf("ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz", "0123456789", "!@#$%^&*-_=+?")

private fun generate(len: Int, sets: List<String>): String {
    val r = SecureRandom()
    val all = sets.joinToString("")
    val c = (sets.map { it[r.nextInt(it.length)] } + List(len - sets.size) { all[r.nextInt(all.length)] }).toMutableList()
    Collections.shuffle(c, r)
    return c.joinToString("")
}

class MainActivity : ComponentActivity() {
    private lateinit var vault: Vault
    private var data by mutableStateOf<Data?>(null)
    private var resumed by mutableStateOf(false)
    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setFlags(FLAG_SECURE, FLAG_SECURE) // blocks screenshots and recents preview
        vault = Vault(this)
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) { data?.let { Home(it) } ?: LockScreen() }
                }
            }
        }
    }
    override fun onResume() { super.onResume(); resumed = true }
    override fun onStop() { super.onStop(); resumed = false; cancel?.cancel(); vault.lock(); data = null }

    private fun finger(enable: Boolean, msg: (String) -> Unit) {
        val fm = getSystemService(FingerprintManager::class.java)
        if (fm == null || !fm.isHardwareDetected || !fm.hasEnrolledFingerprints()) return msg("No fingerprint set up on this phone")
        try {
            val c = vault.fingerCipher(enable)
            cancel?.cancel()
            cancel = CancellationSignal()
            msg("Touch the fingerprint sensor")
            // FingerprintManager is fingerprint-only, so face unlock is never offered
            fm.authenticate(FingerprintManager.CryptoObject(c), cancel, 0, object : FingerprintManager.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult) {
                    vault.fingerDone(result.cryptoObject.cipher, enable)
                    data = vault.load()
                    msg("Fingerprint enabled")
                }
                override fun onAuthenticationFailed() = msg("Not recognised, try again")
                override fun onAuthenticationError(code: Int, text: CharSequence) = msg(text.toString())
            }, null)
        } catch (e: Exception) {
            vault.disableFinger()
            msg("Fingerprint was reset. Use PIN, then enable it again.")
        }
    }

    private fun copy(value: String) {
        val cm = getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("", value)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
        Handler(Looper.getMainLooper()).postDelayed({ cm.clearPrimaryClip() }, 30_000)
    }

    @Composable
    private fun LockScreen() {
        var pin by remember { mutableStateOf("") }
        var first by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val isNew = !vault.isSetUp
        LaunchedEffect(resumed) { if (resumed && vault.hasFinger) finger(false) { msg = it } }

        fun submit() {
            if (pin.length < 6) { msg = "Use at least 6 digits"; return }
            if (isNew && first.isEmpty()) { first = pin; pin = ""; msg = ""; return }
            if (isNew && pin != first) { first = ""; pin = ""; msg = "PINs did not match"; return }
            val entered = pin
            pin = ""
            busy = true
            scope.launch {
                val ok = withContext(Dispatchers.Default) { if (isNew) { vault.setup(entered); true } else vault.unlock(entered) }
                busy = false
                if (!ok) msg = vault.waitSeconds().let { if (it > 0) "Too many tries. Wait $it s" else "Wrong PIN" }
                else if (resumed) { cancel?.cancel(); data = vault.load() }
                else vault.lock()
            }
        }
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Text("🔐 MyVault", style = MaterialTheme.typography.headlineMedium)
            Text(if (!isNew) "Enter PIN" else if (first.isEmpty()) "Create a PIN. It cannot be recovered." else "Confirm PIN")
            OutlinedTextField(pin, { v -> pin = v.filter(Char::isDigit).take(12) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Button({ submit() }, enabled = !busy) { Text(if (busy) "Please wait…" else "Continue") }
            if (vault.hasFinger) TextButton({ finger(false) { msg = it } }) { Text("Use fingerprint") }
            Text(msg)
        }
    }

    @Composable
    private fun Chips(options: List<String>, selected: String, pick: (String) -> Unit) =
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options) { FilterChip(it == selected, { pick(it) }, { Text(it) }) }
        }

    @Composable
    private fun Home(d: Data) {
        var query by remember { mutableStateOf("") }
        var folder by remember { mutableStateOf("All") }
        var editing by remember { mutableStateOf<Item?>(null) }
        var dialog by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("") }
        var hasFinger by remember { mutableStateOf(vault.hasFinger) }
        fun commit(n: Data) { vault.save(n); data = n }

        val current = editing
        if (current != null) {
            Editor(current, d.folders, d.items.any { it.id == current.id }) { result, delete ->
                if (result != null) {
                    val others = d.items.filter { it.id != result.id }
                    commit(d.copy(items = if (delete) others else others + result))
                }
                editing = null
            }
            return
        }
        Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Row {
                TextButton({ dialog = "gen" }) { Text("Generator") }
                TextButton({
                    if (hasFinger) { vault.disableFinger(); hasFinger = false; status = "Fingerprint off" }
                    else finger(true) { status = it; hasFinger = vault.hasFinger }
                }) { Text(if (hasFinger) "Fingerprint off" else "Fingerprint on") }
                TextButton({ vault.lock(); data = null }) { Text("Lock") }
            }
            if (status.isNotEmpty()) Text(status)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
            Chips(listOf("All") + d.folders + "+ Folder", folder) { if (it == "+ Folder") dialog = "folder" else folder = it }
            if (folder != "All" && folder != "General") TextButton({
                commit(Data(d.folders - folder, d.items.map { if (it.folder == folder) it.copy(folder = "General") else it }))
                folder = "All"
            }) { Text("Delete folder (items move to General)") }
            val list = d.items.filter { (folder == "All" || it.folder == folder) && it.title.contains(query, true) }
                .sortedBy { it.title.lowercase() }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.id }) { item ->
                    Card(Modifier.fillMaxWidth().clickable { editing = item }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Text("${item.type} · ${item.folder}")
                        }
                    }
                }
            }
            Button({ dialog = "add" }, Modifier.fillMaxWidth()) { Text("+ Add item") }
        }
        if (dialog == "gen") Generator(null) { dialog = "" }
        if (dialog == "add") AlertDialog({ dialog = "" }, {}, title = { Text("What to add?") }, text = {
            Column {
                templates.forEach { (type, spec) ->
                    TextButton({
                        val fields = spec.split(",").filter { it.isNotEmpty() }
                            .map { Field(it.removePrefix("*"), secret = it.startsWith("*")) }
                        editing = Item(UUID.randomUUID().toString(), type, "", if (folder == "All") "General" else folder, fields)
                        dialog = ""
                    }) { Text(type) }
                }
            }
        })
        if (dialog == "folder") AlertDialog({ dialog = "" }, {
            TextButton({
                val n = name.trim()
                if (n.isNotEmpty() && n != "All" && n !in d.folders) commit(d.copy(folders = d.folders + n))
                name = ""; dialog = ""
            }) { Text("Create") }
        }, title = { Text("New folder") }, text = { OutlinedTextField(name, { name = it }, singleLine = true) })
    }

    @Composable
    private fun Editor(start: Item, folders: List<String>, exists: Boolean, done: (Item?, Boolean) -> Unit) {
        var item by remember { mutableStateOf(start) }
        var shown by remember { mutableStateOf(setOf<Int>()) }
        var genFor by remember { mutableStateOf<Int?>(null) }
        var label by remember { mutableStateOf("") }
        var hidden by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf(false) }
        fun change(i: Int, f: Field) { item = item.copy(fields = item.fields.mapIndexed { n, old -> if (n == i) f else old }) }
        BackHandler { done(null, false) }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Row {
                TextButton({ done(null, false) }) { Text("Cancel") }
                Spacer(Modifier.weight(1f))
                Button({ done(item, false) }, enabled = item.title.isNotBlank()) { Text("Save") }
            }
            OutlinedTextField(item.title, { item = item.copy(title = it) }, Modifier.fillMaxWidth(), label = { Text("Title") })
            Chips(folders, item.folder) { item = item.copy(folder = it) }
            item.fields.forEachIndexed { i, f ->
                OutlinedTextField(f.value, { change(i, f.copy(value = it)) }, Modifier.fillMaxWidth(), label = { Text(f.label) },
                    visualTransformation = if (f.secret && i !in shown) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = if (f.secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ copy(f.value) }) { Text("Copy") }
                    if (f.secret) {
                        TextButton({ shown = if (i in shown) shown - i else shown + i }) { Text(if (i in shown) "Hide" else "Show") }
                        TextButton({ genFor = i }) { Text("Generate") }
                    }
                    TextButton({ item = item.copy(fields = item.fields.filterIndexed { n, _ -> n != i }); shown = emptySet() }) { Text("Remove") }
                }
            }
            OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("New custom field name") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(hidden, { hidden = it })
                Text("Hidden value")
                Spacer(Modifier.weight(1f))
                OutlinedButton({ item = item.copy(fields = item.fields + Field(label.trim(), secret = hidden)); label = "" },
                    enabled = label.isNotBlank()) { Text("Add field") }
            }
            if (exists) TextButton({ if (confirm) done(item, true) else confirm = true }) {
                Text(if (confirm) "Tap again to delete for ever" else "Delete item")
            }
        }
        genFor?.let { i -> Generator({ change(i, item.fields[i].copy(value = it)) }) { genFor = null } }
    }

    @Composable
    private fun Generator(use: ((String) -> Unit)?, close: () -> Unit) {
        var length by remember { mutableStateOf(16f) }
        var on by remember { mutableStateOf(listOf(true, true, true, true)) }
        var round by remember { mutableStateOf(0) }
        val password = remember(length.toInt(), on, round) { generate(length.toInt(), charSets.filterIndexed { i, _ -> on[i] }) }
        AlertDialog(close, {
            TextButton({ if (use != null) use(password) else copy(password); close() }) { Text(if (use != null) "Use" else "Copy") }
        }, dismissButton = { TextButton({ round++ }) { Text("New") } }, title = { Text("Password generator") }, text = {
            Column {
                Text(password, style = MaterialTheme.typography.titleMedium)
                Text("Length: ${length.toInt()}")
                Slider(length, { length = it }, valueRange = 8f..40f)
                listOf("A-Z", "a-z", "0-9", "Symbols").forEachIndexed { i, text ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on[i], { v -> val next = on.mapIndexed { n, old -> if (n == i) v else old }; if (true in next) on = next })
                        Text(text)
                    }
                }
            }
        })
    }
}
