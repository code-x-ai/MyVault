@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class)
package com.vault.app

import android.content.ClipData
import android.content.ClipboardManager
import android.hardware.fingerprint.FingerprintManager
import android.os.*
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.security.SecureRandom
import java.util.Collections
import java.util.UUID
import kotlin.math.log2

private val Obsidian = Color(0xFF080812)
private val Violet = Color(0xFF6425E8)
private val Neon = Color(0xFFA855F7)
private val Cyan = Color(0xFF13D9E8)
private val InputBg = Color(0xFF1C1C2B)
private val Line = Color(0xFF29293B)
private val Muted = Color(0xFF9999B5)
private val scheme = darkColorScheme(primary = Neon, onPrimary = Color.White, primaryContainer = InputBg,
    secondary = Cyan, secondaryContainer = InputBg, onSecondaryContainer = Color(0xFFD8DCEB),
    background = Obsidian, surface = Obsidian, onBackground = Color(0xFFF5F5FF), onSurface = Color(0xFFF5F5FF),
    onSurfaceVariant = Color(0xFFB9B9CD), surfaceContainerLow = Color(0xFF191927), surfaceContainerHigh = Color(0xFF191927),
    surfaceContainerHighest = Color(0xFF141421), outline = Muted, outlineVariant = Line, error = Color(0xFFFF5370))

private val emoji = mapOf("Login" to "🔑", "Card" to "💳", "Bank" to "🏦", "Identity" to "🪪",
    "Wi-Fi" to "📶", "Secure note" to "📝", "Custom" to "🧩")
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
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        window.setFlags(FLAG_SECURE, FLAG_SECURE)
        vault = Vault(this)
        setContent {
            MaterialTheme(scheme) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) { Crossfade(data != null, animationSpec = tween(350), label = "lock") { unlocked -> if (!unlocked) LockScreen() else data?.let { Home(it) } } }
                }
            }
        }
    }
    override fun onResume() { super.onResume(); resumed = true }
    override fun onStop() { super.onStop(); resumed = false; if (pickedAt == 0L) lock() }

    private var outgoing: ByteArray? = null
    private var incoming by mutableStateOf<ByteArray?>(null)
    private var pickedAt = 0L // non-zero while the file picker is open

    private fun lock() { cancel?.cancel(); vault.lock(); data = null }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun pickerClosed() { if (SystemClock.elapsedRealtime() - pickedAt > 60_000) lock(); pickedAt = 0 }

    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        pickerClosed()
        val bytes = outgoing
        outgoing = null
        if (uri != null && bytes != null) {
            val ok = runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }.isSuccess
            toast(if (ok) "Backup saved" else "Could not save backup")
        }
    }
    private val opener = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickerClosed()
        if (uri != null) incoming = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
    }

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
        Toast.makeText(this, "Copied. Clears in 30 s", Toast.LENGTH_SHORT).show()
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
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Obsidian, Obsidian, Color(0xFF253B80)))).verticalScroll(rememberScrollState()).padding(24.dp),
            Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), "Keyora logo", Modifier.size(112.dp).clip(RoundedCornerShape(26.dp)))
            Text("Keyora", style = MaterialTheme.typography.headlineLarge)
            Text("DarkWorld – Your Keys. Our Secret.", color = Cyan)
            Text(if (!isNew) "Welcome back" else if (first.isEmpty()) "Create your PIN" else "Confirm your PIN",
                style = MaterialTheme.typography.headlineMedium)
            Text(if (busy) "Please wait…" else if (pin.isEmpty()) "Enter 6 to 12 digits" else "●  ".repeat(pin.length))
            Text(msg, color = MaterialTheme.colorScheme.error)
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { k ->
                        FilledTonalButton({
                            when (k) { "⌫" -> pin = pin.dropLast(1); "✓" -> submit(); else -> pin = (pin + k).take(12) }
                        }, Modifier.size(72.dp), enabled = !busy, shape = CircleShape, contentPadding = PaddingValues(0.dp)) {
                            Text(k, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
            }
            if (vault.hasFinger) TextButton({ finger(false) { msg = it } }) { Text("Use fingerprint") }
        }
    }

    @Composable
    private fun Chips(options: List<String>, selected: String, pick: (String) -> Unit) =
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options) { FilterChip(it == selected, { pick(it) }, { Text(it) }) }
        }

    @Composable
    private fun Confirm(text: String, yes: String, onYes: () -> Unit, close: () -> Unit) =
        AlertDialog(close, { TextButton(onYes) { Text(yes) } },
            dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text(text) })

    @Composable
    private fun Home(d: Data) {
        var tab by remember { mutableStateOf(0) }
        var query by remember { mutableStateOf("") }
        var folder by remember { mutableStateOf("All") }
        var editing by remember { mutableStateOf<Item?>(null) }
        var dialog by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("") }
        var hasFinger by remember { mutableStateOf(vault.hasFinger) }
        val favs = "★ Favourites"
        fun commit(n: Data) { vault.save(n); data = n }

        val current = editing
        if (current != null) {
            AnimatedVisibility(remember { MutableTransitionState(false).apply { targetState = true } }, enter = fadeIn() + slideInVertically { it / 8 }) { Editor(current, d.folders, d.items.any { it.id == current.id }) { result, delete ->
                if (result != null) {
                    val others = d.items.filter { it.id != result.id }
                    commit(d.copy(items = if (delete) others else others + result))
                }
                editing = null
            } }
            return
        }
        Scaffold(
            bottomBar = { NavPill(tab) { tab = it } },
            floatingActionButton = {
                if (tab == 0) ExtendedFloatingActionButton(text = { Text("Add") },
                    icon = { Icon(Icons.Default.Add, null) }, containerColor = Violet, contentColor = Color.White, onClick = { dialog = "add" })
            }
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
                Text(listOf("Keyora", "Generator", "Settings")[tab], style = MaterialTheme.typography.headlineLarge)
                AnimatedContent(tab, label = "tab", transitionSpec = {
                    val side = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it * side } + fadeIn()) togetherWith (slideOutHorizontally { -it * side } + fadeOut())
                }) { page -> Column(if (page == 0) Modifier else Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { when (page) {
                    0 -> {
                        Input(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
                            placeholder = { Text("Search ${d.items.size} items") }, leadingIcon = { Icon(Icons.Default.Search, null) })
                        Chips(listOf("All", favs) + d.folders + "+ Folder", folder) { if (it == "+ Folder") dialog = "folder" else folder = it }
                        if (folder in d.folders && folder != "General") TextButton({ dialog = "remove" }) { Text("Delete this folder") }
                        val list = d.items.filter {
                            (folder == "All" || (folder == favs && it.fav) || it.folder == folder) && it.title.contains(query, true)
                        }.sortedBy { it.title.lowercase() }
                        if (list.isEmpty()) Text("Nothing here yet. Tap Add to save something.")
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 88.dp)) {
                            items(list, key = { it.id }) { item ->
                                Card(onClick = { editing = item }, modifier = Modifier.animateItem().fillMaxWidth()) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(Modifier.size(44.dp), CircleShape, MaterialTheme.colorScheme.primaryContainer) {
                                            Box(contentAlignment = Alignment.Center) { Text(emoji[item.type] ?: "🧩") }
                                        }
                                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                            Text("${item.type} · ${item.folder}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        item.fields.firstOrNull { it.secret && it.value.isNotEmpty() }?.let { f ->
                                            TextButton({ copy(f.value) }) { Text("Copy") }
                                        }
                                        IconButton({ commit(d.copy(items = d.items.map { if (it.id == item.id) it.copy(fav = !it.fav) else it })) }) {
                                            Icon(Icons.Default.Star, "Favourite",
                                                tint = if (item.fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> Generator("Copy") { copy(it) }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Fingerprint unlock", Modifier.weight(1f))
                            Switch(hasFinger, colors = SwitchDefaults.colors(checkedTrackColor = Violet, uncheckedTrackColor = Color(0xFF39394A)), onCheckedChange = { on ->
                                if (on) finger(true) { status = it; hasFinger = vault.hasFinger }
                                else { vault.disableFinger(); hasFinger = false; status = "" }
                            })
                        }
                        Text(status)
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) {
                                Text("Security", style = MaterialTheme.typography.titleMedium)
                                Text("Vault: AES-256-GCM")
                                Text("PIN: PBKDF2-SHA256, 310,000 rounds")
                                Text("Key protection: ${remember { vault.hardwareLevel() }}")
                                Text("Internet permission: none")
                            }
                        }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                                Text("Backup", style = MaterialTheme.typography.titleMedium)
                                Text("Encrypted .kyr file")
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button({ dialog = "export" }, colors = violet()) { Text("Export") }
                                    OutlinedButton({ pickedAt = SystemClock.elapsedRealtime(); opener.launch(arrayOf("*/*")) }) { Text("Import") }
                                }
                            }
                        }
                        Button({ lock() }, Modifier.fillMaxWidth(), colors = violet()) { Text("Lock now") }
                    }
                } } }
            }
        }
        if (dialog == "export") BackupDialog(d, true, { dialog = "" }) {}
        if (incoming != null) BackupDialog(d, false, { incoming = null }) { other ->
            val added = other.items.filter { o -> d.items.none { it.id == o.id } }
            commit(Data((d.folders + other.folders).distinct(), d.items + added))
            toast("Imported ${added.size} new items")
        }
        if (dialog == "add") ModalBottomSheet({ dialog = "" }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                templates.forEach { (type, spec) ->
                    ListItem(headlineContent = { Text(type) }, leadingContent = { Text(emoji[type] ?: "🧩") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            val fields = spec.split(",").filter { it.isNotEmpty() }
                                .map { Field(it.removePrefix("*"), secret = it.startsWith("*")) }
                            editing = Item(UUID.randomUUID().toString(), type, "", if (folder in d.folders) folder else "General", fields)
                            dialog = ""
                        })
                }
            }
        }
        if (dialog == "folder") AlertDialog({ dialog = "" }, {
            TextButton({
                val n = name.trim()
                if (n.isNotEmpty() && n != "All" && n != favs && n !in d.folders) commit(d.copy(folders = d.folders + n))
                name = ""; dialog = ""
            }) { Text("Create") }
        }, title = { Text("New folder") }, text = { Input(name, { name = it }, singleLine = true) })
        if (dialog == "remove") Confirm("Delete folder? Items move to General.", "Delete", {
            commit(Data(d.folders - folder, d.items.map { if (it.folder == folder) it.copy(folder = "General") else it }))
            folder = "All"; dialog = ""
        }) { dialog = "" }
    }

    @Composable
    private fun Editor(start: Item, folders: List<String>, exists: Boolean, done: (Item?, Boolean) -> Unit) {
        var item by remember { mutableStateOf(start) }
        var edit by remember { mutableStateOf(!exists) }
        var shown by remember { mutableStateOf(setOf<Int>()) }
        var genFor by remember { mutableStateOf<Int?>(null) }
        var label by remember { mutableStateOf("") }
        var hidden by remember { mutableStateOf(false) }
        var ask by remember { mutableStateOf("") }
        fun change(i: Int, f: Field) { item = item.copy(fields = item.fields.mapIndexed { n, old -> if (n == i) f else old }) }
        fun back() { if (edit && item != start) ask = "discard" else done(null, false) }
        fun toggle(i: Int) { shown = if (i in shown) shown - i else shown + i }
        BackHandler { back() }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text("${emoji[item.type] ?: "🧩"} ${item.type}", Modifier.weight(1f))
                if (edit) Button({ done(item, false) }, enabled = item.title.isNotBlank(), colors = violet()) { Text("Save") }
                else FilledTonalButton({ edit = true }) { Text("Edit") }
            }
            if (edit) {
                Input(item.title, { item = item.copy(title = it) }, Modifier.fillMaxWidth(), label = { Text("Title") })
                Chips(folders, item.folder) { item = item.copy(folder = it) }
            } else Text(item.title, style = MaterialTheme.typography.headlineMedium)
            item.fields.forEachIndexed { i, f ->
                val masked = f.secret && i !in shown
                if (edit) {
                    Input(f.value, { change(i, f.copy(value = it)) }, Modifier.fillMaxWidth(), label = { Text(f.label) },
                        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = if (f.secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
                        trailingIcon = {
                            IconButton({ item = item.copy(fields = item.fields.filterIndexed { n, _ -> n != i }); shown = emptySet() }) {
                                Icon(Icons.Default.Close, "Remove field")
                            }
                        })
                    if (f.secret) Row {
                        TextButton({ toggle(i) }) { Text(if (masked) "Show" else "Hide") }
                        TextButton({ genFor = i }) { Text("Generate") }
                    }
                } else if (f.value.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.label, style = MaterialTheme.typography.labelMedium)
                            Text(if (masked) "••••••••" else f.value)
                        }
                        if (f.secret) TextButton({ toggle(i) }) { Text(if (masked) "Show" else "Hide") }
                        TextButton({ copy(f.value) }) { Text("Copy") }
                    }
                }
            }
            if (edit) {
                Input(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("New custom field name") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(hidden, { hidden = it })
                    Text("Hidden value", Modifier.weight(1f))
                    OutlinedButton({ item = item.copy(fields = item.fields + Field(label.trim(), secret = hidden)); label = "" },
                        enabled = label.isNotBlank()) { Text("Add field") }
                }
                if (exists) TextButton({ ask = "delete" }) { Text("Delete item", color = MaterialTheme.colorScheme.error) }
            }
        }
        genFor?.let { i ->
            ModalBottomSheet({ genFor = null }) {
                Column(Modifier.padding(24.dp)) { Generator("Use password") { change(i, item.fields[i].copy(value = it)); genFor = null } }
            }
        }
        if (ask == "delete") Confirm("Delete this item for ever?", "Delete", { done(item, true) }) { ask = "" }
        if (ask == "discard") Confirm("Discard unsaved changes?", "Discard", { done(null, false) }) { ask = "" }
    }

    @Composable
    private fun Generator(action: String, use: (String) -> Unit) {
        var length by remember { mutableStateOf(16f) }
        var on by remember { mutableStateOf(listOf(true, true, true, true)) }
        var round by remember { mutableStateOf(0) }
        val sets = charSets.filterIndexed { i, _ -> on[i] }
        val password = remember(length.toInt(), on, round) { generate(length.toInt(), sets) }
        val bits = length.toInt() * log2(sets.sumOf { it.length }.toFloat())
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Text(password, Modifier.padding(20.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleLarge)
            }
            LinearProgressIndicator(progress = { (bits / 128f).coerceAtMost(1f) }, modifier = Modifier.fillMaxWidth())
            Text("${if (bits < 40) "Weak" else if (bits < 70) "Fair" else if (bits < 100) "Strong" else "Very strong"} · ${length.toInt()} characters")
            Slider(length, { length = it }, valueRange = 8f..40f)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("A-Z", "a-z", "0-9", "#$&").forEachIndexed { i, text ->
                    FilterChip(on[i], {
                        val next = on.mapIndexed { n, old -> if (n == i) !old else old }
                        if (true in next) on = next
                    }, { Text(text) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ round++ }) { Text("New") }
                Button({ use(password) }, colors = violet()) { Text(action) }
            }
        }
    }

    @Composable
    private fun violet() = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.White)

    @Composable
    private fun Input(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
        label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
        leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
        singleLine: Boolean = false, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(16.dp),
        visualTransformation: VisualTransformation = VisualTransformation.None,
        keyboardOptions: KeyboardOptions = KeyboardOptions.Default) =
        OutlinedTextField(value, onChange, modifier, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
            trailingIcon = trailingIcon, singleLine = singleLine, shape = shape, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan,
                focusedLabelColor = Cyan, cursorColor = Cyan, unfocusedBorderColor = Line,
                focusedContainerColor = InputBg, unfocusedContainerColor = InputBg))

    @Composable
    private fun NavPill(tab: Int, pick: (Int) -> Unit) {
        val tabs = listOf("Vault" to Icons.Default.Lock, "Generator" to Icons.Default.Refresh, "Settings" to Icons.Default.Settings)
        BoxWithConstraints(Modifier.padding(16.dp).fillMaxWidth().height(68.dp).clip(CircleShape)
            .background(Color(0xFF0D0D18)).border(1.dp, Line, CircleShape).padding(6.dp)) {
            val width = maxWidth / 3
            val x by animateDpAsState(width * tab, spring(dampingRatio = 0.7f, stiffness = 400f), label = "pill")
            Box(Modifier.offset(x = x).width(width).fillMaxHeight().clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(Violet, Neon))))
            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { i, (text, icon) ->
                    Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { pick(i) },
                        Arrangement.Center, Alignment.CenterHorizontally) {
                        Icon(icon, null, tint = if (i == tab) Color.White else Muted)
                        Text(text, color = if (i == tab) Color.White else Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }

    @Composable
    private fun BackupDialog(d: Data, export: Boolean, close: () -> Unit, merge: (Data) -> Unit) {
        var pass by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val secret = KeyboardOptions(keyboardType = KeyboardType.Password)
        AlertDialog(close, {
            TextButton({
                if (export && (pass.length < 8 || pass != again)) msg = "Use 8+ characters and type it twice"
                else {
                    busy = true
                    scope.launch {
                        try {
                            if (export) {
                                outgoing = withContext(Dispatchers.Default) { vault.exportBackup(d, pass) }
                                pickedAt = SystemClock.elapsedRealtime()
                                saver.launch("Keyora-${java.time.LocalDate.now()}.kyr")
                            } else {
                                val bytes = incoming!!
                                merge(withContext(Dispatchers.Default) { vault.readBackup(bytes, pass) })
                            }
                            close()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { msg = "Wrong password or not a Keyora backup"; busy = false }
                    }
                }
            }, enabled = !busy) { Text(if (busy) "Please wait…" else if (export) "Export" else "Import") }
        }, dismissButton = { TextButton(close) { Text("Cancel") } },
            title = { Text(if (export) "Set a backup password" else "Enter backup password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Input(pass, { pass = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = secret)
                    if (export) Input(again, { again = it }, singleLine = true, label = { Text("Repeat") },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = secret)
                    Text(msg, color = MaterialTheme.colorScheme.error)
                }
            })
    }
}
