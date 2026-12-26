@file:Suppress("DEPRECATION")
@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.vault.app

import android.content.ClipData
import android.content.ClipboardManager
import android.hardware.fingerprint.FingerprintManager
import android.os.*
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.widget.Toast
import android.net.Uri
import android.hardware.biometrics.BiometricPrompt
import org.json.JSONObject
import android.content.Intent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.File
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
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
private val lightScheme = lightColorScheme(primary = Violet, onPrimary = Color.White, primaryContainer = Color(0xFFE9DEFF),
    secondary = Color(0xFF00707A), secondaryContainer = Color(0xFFECEAF6), onSecondaryContainer = Color(0xFF1A1A2A),
    tertiaryContainer = Color(0xFFDCD4FF), background = Color(0xFFF8F7FD), surface = Color(0xFFF8F7FD),
    surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
    outlineVariant = Color(0xFFD8D6E6), error = Color(0xFFC4213F))
private val scheme = darkColorScheme(tertiaryContainer = Color(0xFF253B80), primary = Neon, onPrimary = Color.White, primaryContainer = InputBg,
    secondary = Cyan, secondaryContainer = InputBg, onSecondaryContainer = Color(0xFFD8DCEB),
    background = Obsidian, surface = Obsidian, onBackground = Color(0xFFF5F5FF), onSurface = Color(0xFFF5F5FF),
    onSurfaceVariant = Color(0xFFB9B9CD), surfaceContainerLow = Color(0xFF191927), surfaceContainerHigh = Color(0xFF191927),
    surfaceContainerHighest = Color(0xFF141421), outline = Muted, outlineVariant = Line, error = Color(0xFFFF5370))

private val icons = mapOf("Login" to Icons.Rounded.Password, "Card" to Icons.Rounded.CreditCard,
    "Bank" to Icons.Rounded.AccountBalance, "Identity" to Icons.Rounded.Badge, "Wi-Fi" to Icons.Rounded.Wifi,
    "Secure note" to Icons.Rounded.Description, "API key" to Icons.Rounded.Key, "Access token" to Icons.Rounded.VpnKey,
    "SSH key" to Icons.Rounded.Terminal, "Database" to Icons.Rounded.Storage, "Env secrets" to Icons.Rounded.Code,
    "Recovery codes" to Icons.Rounded.Restore)
private fun icon(type: String) = icons[type] ?: Icons.Rounded.Tune
private val templates = mapOf(
    "Login" to "Username,*Password,Website,Notes",
    "Card" to "Cardholder,*Card number,Expiry,*CVV,*Card PIN",
    "Bank" to "Bank name,Account holder,*Account number,IFSC/SWIFT,*Net banking password,*UPI PIN",
    "Identity" to "Full name,*ID number,Date of birth,Expiry",
    "Wi-Fi" to "Network name,*Password",
    "Secure note" to "Note",
    "API key" to "Service,*API key,*Secret key,Client ID,Environment,Notes",
    "Access token" to "Service,*Token,Scopes,Expiry",
    "SSH key" to "Host,Username,*Private key,Public key,*Passphrase",
    "Database" to "Host,Port,Database name,Username,*Password,*Connection string",
    "Env secrets" to "Project,*Environment variables",
    "Recovery codes" to "Service,*Codes",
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
        loadSettings()
        setContent { SecureClipboard {
            LaunchedEffect(splash, resumed) { if (splash && resumed) { delay(1600); splash = false } }
            LaunchedEffect(light) {
                val bars = if (light) SystemBarStyle.light(0, 0) else SystemBarStyle.dark(0)
                enableEdgeToEdge(bars, bars)
            }
            LaunchedEffect(data != null) {
                lastTouch = SystemClock.elapsedRealtime()
                while (data != null) {
                    delay(1000)
                    if (SystemClock.elapsedRealtime() - lastTouch > minutes * 60_000L) lock()
                }
            }
            MaterialTheme(if (light) lightScheme else scheme) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) { Crossfade(if (splash) 0 else if (data == null) 1 else 2, animationSpec = tween(450), label = "screen") { screen ->
                        when (screen) { 0 -> Splash(); 1 -> LockScreen(); else -> data?.let { Home(it) } }
                    }
                        viewing?.let { f ->
                            Surface(Modifier.fillMaxSize()) {
                                val bytes by produceState<ByteArray?>(null, f) {
                                    value = withContext(Dispatchers.IO) { runCatching { vault.readFile(f.id) }.getOrDefault(ByteArray(0)) }
                                }
                                bytes?.let { b -> Viewer(f.name, f.type, b, { lastTouch = SystemClock.elapsedRealtime() }, { copy(it) }) { viewing = null } }
                                    ?: Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                            }
                        }
                    }
                }
            }
        } }
    }
    override fun onResume() { super.onResume(); resumed = true }
    override fun onStop() { super.onStop(); resumed = false; if (pickedAt == 0L) { lock(); splash = true } }

    private var outgoing: File? = null
    private var incoming by mutableStateOf<File?>(null)
    private var pickedAt = 0L // non-zero while the file picker is open
    private var picked by mutableStateOf<Uri?>(null)
    private var viewing by mutableStateOf<Att?>(null)
    private var light by mutableStateOf(false)
    private var folderView by mutableStateOf(true)
    private var minutes by mutableStateOf(1)
    private var clipSeconds by mutableStateOf(30)
    private var splash by mutableStateOf(true)
    private var cwd by mutableStateOf("")
    private var sel by mutableStateOf(setOf<String>())
    private var opened by mutableStateOf(setOf<String>())
    private var inDisplay by mutableStateOf(false)
    private var lastTouch = 0L
    private val ui by lazy { getSharedPreferences("ui", 0) }
    override fun onUserInteraction() { super.onUserInteraction(); lastTouch = SystemClock.elapsedRealtime() }
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickerClosed()
        if (data != null) picked = uri
    }

    private fun lock() { cancel?.cancel(); viewing = null; picked = null; opened = emptySet(); sel = emptySet(); cwd = ""; vault.lock(); data = null }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun pickerClosed() { if (SystemClock.elapsedRealtime() - pickedAt > minutes * 60_000L) lock(); pickedAt = 0; lastTouch = SystemClock.elapsedRealtime() }

    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        pickerClosed()
        val bytes = outgoing
        outgoing = null
        if (uri != null && bytes != null) {
            val ok = runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { out -> bytes.inputStream().use { it.copyTo(out) } } }.isSuccess
            bytes.delete()
            toast(if (ok) "Backup saved" else "Could not save backup")
        }
    }
    private val opener = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickerClosed()
        if (uri != null) incoming = runCatching {
            File(cacheDir, "in.kyr").also { f -> contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } } }
        }.getOrNull()
    }

    private fun finger(enable: Boolean, msg: (String) -> Unit) {
        val fm = getSystemService(FingerprintManager::class.java)
        if (fm == null || !fm.isHardwareDetected || !fm.hasEnrolledFingerprints()) return msg("No fingerprint set up on this phone")
        try {
            val c = vault.fingerCipher(enable)
            cancel?.cancel()
            cancel = CancellationSignal()
            if (inDisplay) {
                // The system dialog shows where an under-screen sensor is
                BiometricPrompt.Builder(this).setTitle("Touch the fingerprint sensor")
                    .setNegativeButton("Use PIN", mainExecutor) { _, _ -> msg("") }.build()
                    .authenticate(BiometricPrompt.CryptoObject(c), cancel!!, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            vault.fingerDone(result.cryptoObject.cipher!!, enable)
                            data = vault.load()
                            msg("Fingerprint enabled")
                        }
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = msg(errString.toString())
                    })
                return
            }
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
        toast("Copied. Clears in $clipSeconds s")
        startService(Intent(this, ClipService::class.java).putExtra("s", clipSeconds))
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
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.tertiaryContainer))).verticalScroll(rememberScrollState()).padding(24.dp),
            Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), "Keyora logo", Modifier.size(112.dp).clip(RoundedCornerShape(26.dp)))
            Text("Keyora", style = MaterialTheme.typography.headlineLarge)
            Text("DarkWorld – Your Keys. Our Secret.", color = MaterialTheme.colorScheme.secondary)
            Text(if (!isNew) "Welcome back" else if (first.isEmpty()) "Create your PIN" else "Confirm your PIN",
                style = MaterialTheme.typography.headlineMedium)
            Box(Modifier.height(28.dp), Alignment.Center) {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                else if (pin.isEmpty()) Text("Enter 6 to 12 digits")
                else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(pin.length) { Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) }
                }
            }
            Text(msg, color = MaterialTheme.colorScheme.error)
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { k ->
                        FilledTonalButton({
                            when (k) { "⌫" -> pin = pin.dropLast(1); "✓" -> submit(); else -> pin = (pin + k).take(12) }
                        }, Modifier.size(72.dp), enabled = !busy, shape = CircleShape, contentPadding = PaddingValues(0.dp)) {
                            when (k) {
                                "⌫" -> Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete")
                                "✓" -> Icon(Icons.Rounded.Check, "Unlock")
                                else -> Text(k, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
                }
            }
            if (vault.hasFinger) TextButton({ finger(false) { msg = it } }) { Icon(Icons.Rounded.Fingerprint, null, Modifier.padding(end = 8.dp)); Text("Use fingerprint") }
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
        var query by remember { mutableStateOf("") }
        var folder by remember { mutableStateOf("All") }
        var editing by remember { mutableStateOf<Item?>(null) }
        var dialog by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("") }
        var hasFinger by remember { mutableStateOf(vault.hasFinger) }
        val pager = rememberPagerState { 3 }
        val scope = rememberCoroutineScope()
        val favs = "Favourites"
        fun commit(n: Data) { vault.save(n); data = n }
        fun inside(i: Item, f: String) = f == "All" || (f == favs && i.fav) || i.folder == f

        AnimatedContent(editing, label = "editor", contentKey = { it != null }, transitionSpec = {
            (fadeIn(tween(250)) + slideInVertically(tween(300)) { if (targetState != null) it / 10 else 0 }) togetherWith fadeOut(tween(150))
        }) { current ->
            if (current != null) Editor(current, d.folders.filter { !locked(d, it) }, d.items.any { it.id == current.id }) { result, delete ->
                if (result != null) {
                    val others = d.items.filter { it.id != result.id }
                    commit(if (delete) d.copy(items = others, bin = d.bin + current.copy(deletedAt = System.currentTimeMillis()))
                        else d.copy(items = others + result))
                }
                editing = null
            } else Scaffold(
                bottomBar = {
                    NavPill({ pager.currentPage + pager.currentPageOffsetFraction }, pager.targetPage) {
                        scope.launch { pager.animateScrollToPage(it, animationSpec = tween(350, easing = FastOutSlowInEasing)) }
                    }
                },
                floatingActionButton = {
                    AnimatedVisibility(pager.targetPage == 0, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                        ExtendedFloatingActionButton(text = { Text("Add") }, icon = { Icon(Icons.Default.Add, null) },
                            containerColor = Violet, contentColor = Color.White, onClick = { dialog = "add" })
                    }
                }
            ) { pad ->
                BackHandler((cwd != "" || sel.isNotEmpty()) && pager.currentPage == 0) {
                    if (sel.isNotEmpty()) sel = emptySet() else cwd = cwd.substringBeforeLast('/', "")
                }
                HorizontalPager(pager, Modifier.fillMaxSize().padding(pad), beyondViewportPageCount = 2) { page ->
                    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)
                        .then(if (page == 0) Modifier else Modifier.verticalScroll(rememberScrollState())), Arrangement.spacedBy(12.dp)) {
                        Text(listOf("Keyora", "Generator", "Settings")[page], style = MaterialTheme.typography.headlineLarge)
                        when (page) {
                            0 -> {
                                Input(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
                                    placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Default.Search, null) })
                                Browser(d, query, { commit(it) }) { editing = it }
                            }
                            1 -> Generator("Copy") { copy(it) }
                            else -> {
                                Toggle("Light mode", light) { light = it; ui.edit().putBoolean("light", it).apply() }
                                Toggle("Show folders first", folderView) { folderView = it; folder = "All"; ui.edit().putBoolean("folders", it).apply() }
                                Toggle("Sensor is under the screen", inDisplay) { inDisplay = it; ui.edit().putBoolean("indisplay", it).apply() }
                                Toggle("Fingerprint unlock", hasFinger) { on ->
                                    if (on) finger(true) { status = it; hasFinger = vault.hasFinger }
                                    else { vault.disableFinger(); hasFinger = false; status = "" }
                                }
                                if (status.isNotEmpty()) Text(status)
                                Text("Auto-lock after $minutes min of inactivity")
                                Slider(minutes.toFloat(), { minutes = it.roundToInt(); ui.edit().putInt("min", minutes).apply() },
                                    valueRange = 1f..10f, steps = 8)
                                Text("Clear clipboard after $clipSeconds seconds")
                                Slider(clipSeconds.toFloat(), { clipSeconds = it.roundToInt(); ui.edit().putInt("clip", clipSeconds).apply() },
                                    valueRange = 30f..120f, steps = 5)
                                OutlinedButton({ dialog = "pin" }, Modifier.fillMaxWidth()) { Text("Change PIN") }
                                OutlinedButton({ dialog = "bin" }, Modifier.fillMaxWidth()) { Text("Recycle bin (${d.bin.size + d.gone.size})") }
                                Panel("Your vault") {
                                    Text("${d.items.size} items · ${d.items.sumOf { it.files.size }} attachments")
                                    d.folders.forEach { f ->
                                        Row { Icon(Icons.Rounded.Folder, null, Modifier.padding(end = 8.dp)); Text(f, Modifier.weight(1f)); Text("${d.items.count { it.folder == f }}") }
                                    }
                                }
                                Panel("Security") {
                                    Text("Vault and files: AES-256-GCM")
                                    val level by produceState("Checking") { value = withContext(Dispatchers.IO) { vault.hardwareLevel() } }
                                    Text("Key protection: $level")
                                    Text("Internet permission: none")
                                }
                                Panel("Backup") {
                                    Text("Encrypted .kyr file, attachments included")
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Button({ dialog = "export" }, colors = violet()) { Text("Export") }
                                        OutlinedButton({ pickedAt = SystemClock.elapsedRealtime(); opener.launch(arrayOf("*/*")) }) { Text("Import") }
                                    }
                                }
                                Button({ lock() }, Modifier.fillMaxWidth(), colors = violet()) { Text("Lock now") }
                            }
                        }
                    }
                }
            }
        }
        if (dialog == "pin") PinDialog { dialog = "" }
        if (dialog == "bin") Bin(d, { commit(it) }) { dialog = "" }
        if (dialog == "export") BackupDialog(d, true, { dialog = "" }) {}
        if (incoming != null) BackupDialog(d, false, { incoming?.delete(); incoming = null }) { other ->
            val added = other.items.filter { o -> d.items.none { it.id == o.id } }
            commit(d.copy(folders = (d.folders + other.folders).distinct(), items = d.items + added,
                bin = d.bin.filter { b -> added.none { it.id == b.id } }, pins = d.pins + other.pins, locks = other.locks + d.locks))
            applySettings(other.settings)
            toast("Imported ${added.size} new items")
        }
        if (dialog == "add") ModalBottomSheet({ dialog = "" }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                templates.forEach { (type, spec) ->
                    ListItem(headlineContent = { Text(type) }, leadingContent = { Avatar(icon(type)) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            val fields = spec.split(",").filter { it.isNotEmpty() }
                                .map { Field(it.removePrefix("*"), secret = it.startsWith("*")) }
                            editing = Item(UUID.randomUUID().toString(), type, "", if (cwd in d.folders) cwd else "General", fields)
                            dialog = ""
                        })
                }
            }
        }
        if (dialog == "folder") AlertDialog({ dialog = "" }, {
            TextButton({
                val n = name.trim()
                if (n.isNotEmpty() && n != "All" && n != favs && n != "+ Folder" && n !in d.folders) commit(d.copy(folders = d.folders + n))
                name = ""; dialog = ""
            }) { Text("Create") }
        }, title = { Text("New folder") }, text = { Input(name, { name = it }, singleLine = true) })
        if (dialog == "remove") Confirm("Delete folder? Its items move to the Recycle bin.", "Delete", {
            val (gone, kept) = d.items.partition { it.folder == folder }
            commit(d.copy(folders = d.folders - folder, items = kept, bin = d.bin + gone.map { it.copy(deletedAt = System.currentTimeMillis()) }))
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
                Icon(icon(item.type), null, Modifier.padding(end = 8.dp), MaterialTheme.colorScheme.primary)
                Text(item.type, Modifier.weight(1f))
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
            Attachments(item, edit) { item = item.copy(files = it) }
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
        if (ask == "delete") Confirm("Move this item to the Recycle bin?", "Move", { done(item, true) }) { ask = "" }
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
        OutlinedTextField(value, { lastTouch = SystemClock.elapsedRealtime(); onChange(it) }, modifier, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
            trailingIcon = trailingIcon, singleLine = singleLine, shape = shape, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaterialTheme.colorScheme.secondary,
                focusedLabelColor = MaterialTheme.colorScheme.secondary, cursorColor = MaterialTheme.colorScheme.secondary, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.secondaryContainer, unfocusedContainerColor = MaterialTheme.colorScheme.secondaryContainer))

    @Composable
    private fun NavPill(position: () -> Float, selected: Int, pick: (Int) -> Unit) {
        val tabs = listOf("Vault" to Icons.Rounded.Lock, "Generator" to Icons.Rounded.Password, "Settings" to Icons.Rounded.Settings)
        val colors = MaterialTheme.colorScheme
        BoxWithConstraints(Modifier.padding(16.dp).fillMaxWidth().height(68.dp).clip(CircleShape)
            .background(colors.surfaceContainerLow).border(1.dp, colors.outlineVariant, CircleShape).padding(6.dp)) {
            // position is read only while drawing, so sliding causes no recomposition
            Box(Modifier.width(maxWidth / 3).fillMaxHeight().graphicsLayer { translationX = size.width * position() }
                .clip(CircleShape).background(Brush.horizontalGradient(listOf(Violet, Neon))))
            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { i, (text, image) ->
                    val tint by animateColorAsState(if (i == selected) Color.White else colors.onSurfaceVariant, tween(300), label = "tint")
                    Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { pick(i) },
                        Arrangement.Center, Alignment.CenterHorizontally) {
                        Icon(image, null, tint = tint)
                        Text(text, color = tint, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }

    @Composable
    private fun Avatar(image: ImageVector) =
        Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
            Icon(image, null, tint = MaterialTheme.colorScheme.primary)
        }

    private fun readable(size: Long) = if (size < 1_048_576) "${maxOf(1L, size / 1024)} KB" else "%.1f MB".format(size / 1048576.0)

    @Composable
    private fun Toggle(text: String, on: Boolean, change: (Boolean) -> Unit) =
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f))
            Switch(on, change, colors = SwitchDefaults.colors(checkedTrackColor = Violet))
        }

    @Composable
    private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) =
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                content()
            }
        }

    @Composable
    private fun Attachments(item: Item, edit: Boolean, change: (List<Att>) -> Unit) {
        var msg by remember { mutableStateOf("") }
        var draft by remember { mutableStateOf<Att?>(null) }
        var save by remember { mutableStateOf<Att?>(null) }
        save?.let { f -> Confirm("Save an unprotected copy to Downloads?", "Download", { download(f); save = null }) { save = null } }
        val files by rememberUpdatedState(item.files)
        LaunchedEffect(picked) {
            val uri = picked ?: return@LaunchedEffect
            try {
                val added = withContext(Dispatchers.IO) { vault.attach(contentResolver, uri) }
                change(files + added)
                msg = ""
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { msg = e.message ?: "Could not add file" }
            picked = null
        }
        if (edit || item.files.isNotEmpty()) Text("Attachments", style = MaterialTheme.typography.titleMedium)
        item.files.forEach { f ->
            val format = f.name.substringAfterLast('.', f.type.substringAfter('/')).uppercase()
            val size = remember(f.id) { vault.fileSize(f.id) }
            Card({ viewing = f }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(if (f.type.startsWith("image/")) Icons.Rounded.Image else if (f.type.startsWith("audio/")) Icons.Rounded.MusicNote else if (f.type.startsWith("text/")) Icons.Rounded.Description else Icons.Rounded.PictureAsPdf)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("$format · ${readable(size)}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ save = f }) { Icon(Icons.Rounded.Download, "Download") }
                    if (edit && f.type.startsWith("text/")) IconButton({ draft = f }) { Icon(Icons.Rounded.Edit, "Edit text") }
                    if (edit) IconButton({ change(item.files - f) }) { Icon(Icons.Rounded.Close, "Remove file") }
                }
            }
        }
        if (edit) {
            OutlinedButton({ pickedAt = SystemClock.elapsedRealtime(); filePicker.launch(arrayOf("image/*", "application/pdf", "audio/*", "text/*")) }) { Icon(Icons.Rounded.AttachFile, null, Modifier.padding(end = 8.dp)); Text("Attach file") }
            OutlinedButton({ draft = Att("", "", "text/plain") }) { Text("New text file") }
            Text("Image 5 MB · PDF 10 MB · Audio 4 MB · Text 2 MB", style = MaterialTheme.typography.bodySmall)
            if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error)
        }
        draft?.let { old -> TextDialog(old, { draft = null }) { att -> change(files - old + att); draft = null } }
    }

    @Composable
    private fun SecureClipboard(content: @Composable () -> Unit) {
        val base = LocalClipboardManager.current
        val safe = remember(base) {
            object : androidx.compose.ui.platform.ClipboardManager by base {
                override fun setText(annotatedString: AnnotatedString) { copy(annotatedString.text) }
            }
        }
        CompositionLocalProvider(LocalClipboardManager provides safe, content = content)
    }

    @Composable
    private fun Splash() {
        val wave by rememberInfiniteTransition(label = "wave")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "ring")
        val pop = remember { Animatable(0.6f) }
        LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 200f)) }
        val color = MaterialTheme.colorScheme.primary
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.size(340.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    repeat(3) { i ->
                        val p = (wave + i / 3f) % 1f
                        drawCircle(color, size.minDimension / 2 * (0.5f + 0.5f * p), alpha = (1f - p) * 0.6f, style = Stroke(3.dp.toPx()))
                    }
                }
                Image(painterResource(R.drawable.logo), "Keyora logo",
                    Modifier.size(180.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(RoundedCornerShape(42.dp)))
            }
            Text("Keyora", style = MaterialTheme.typography.displaySmall)
        }
    }

    @Composable
    private fun TextDialog(old: Att, close: () -> Unit, saved: (Att) -> Unit) {
        var name by remember { mutableStateOf(old.name.removeSuffix(".txt")) }
        var text by remember { mutableStateOf(if (old.id.isEmpty()) "" else vault.readFile(old.id).decodeToString()) }
        AlertDialog({}, {
            TextButton({
                val att = Att(UUID.randomUUID().toString(), name.trim().ifEmpty { "Note" } + ".txt", "text/plain")
                vault.writeFile(att.id, text.toByteArray())
                saved(att)
            }) { Text("Save") }
        }, dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text("Text file") }, text = {
            SecureClipboard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Input(name, { name = it }, singleLine = true, label = { Text("Name") })
                    Input(text, { text = it }, Modifier.fillMaxWidth().height(240.dp), label = { Text("Content") })
                }
            }
        })
    }

    @Composable
    private fun PinDialog(close: () -> Unit) {
        var old by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val digits = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
        AlertDialog(close, {
            TextButton({
                if (new.length !in 6..12 || !new.all { it.isDigit() } || new != again) msg = "New PIN: 6 to 12 digits, typed twice"
                else {
                    busy = true
                    scope.launch {
                        if (withContext(Dispatchers.Default) { vault.changePin(old, new) }) { toast("PIN changed"); close() }
                        else { msg = vault.waitSeconds().let { if (it > 0) "Wait $it s" else "Current PIN is wrong" }; busy = false }
                    }
                }
            }, enabled = !busy) { Text("Change") }
        }, dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text("Change PIN") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Input(old, { old = it }, label = { Text("Current PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = digits)
                Input(new, { new = it }, label = { Text("New PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = digits)
                Input(again, { again = it }, label = { Text("Repeat new PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = digits)
                Text(msg, color = MaterialTheme.colorScheme.error)
            }
        })
    }

    @Composable
    private fun Bin(d: Data, commit: (Data) -> Unit, close: () -> Unit) {
        var doomed by remember { mutableStateOf(listOf<Item>()) }
        var purge by remember { mutableStateOf<String?>(null) }
        fun restore(list: List<Item>) = commit(d.copy(folders = (d.folders + list.map { it.folder }).distinct(),
            items = d.items + list.map { it.copy(deletedAt = 0) }, bin = d.bin - list.toSet(), gone = d.gone - list.flatMap { parents(it.folder) }.toSet()))
        ModalBottomSheet(close) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
                Text("Recycle bin", style = MaterialTheme.typography.titleLarge)
                Text(if (d.bin.isEmpty() && d.gone.isEmpty()) "The bin is empty." else "Deleted for good after 30 days.")
                d.gone.keys.filter { it.substringBeforeLast('/', "") !in d.gone.keys }.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(Icons.Rounded.Folder)
                        Text(p, Modifier.weight(1f).padding(start = 12.dp))
                        IconButton({ commit(d.restoreFolder(p)) }) { Icon(Icons.Rounded.Restore, "Restore folder") }
                        IconButton({ purge = p }) { Icon(Icons.Rounded.DeleteForever, "Delete folder for ever") }
                    }
                }
                d.bin.groupBy { it.folder }.forEach { (folder, list) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(folder, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton({ restore(list) }) { Text("Restore all") }
                    }
                    list.forEach { i ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(icon(i.type))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(if (locked(d, i.folder)) "Protected item" else i.title, maxLines = 1)
                                Text("${30 - (System.currentTimeMillis() - i.deletedAt) / 86_400_000} days left", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton({ restore(listOf(i)) }) { Icon(Icons.Rounded.Restore, "Restore") }
                            IconButton({ doomed = listOf(i) }) { Icon(Icons.Rounded.DeleteForever, "Delete for ever") }
                        }
                    }
                }
                if (d.bin.isNotEmpty() || d.gone.isNotEmpty()) Button({ if (d.bin.isEmpty()) commit(d.copy(gone = emptyMap())) else doomed = d.bin }, Modifier.fillMaxWidth(), colors = violet()) { Text("Empty recycle bin") }
            }
        }
        purge?.let { p ->
            Confirm("Delete this folder and its items for ever?", "Delete", {
                commit(d.copy(gone = d.gone.filterKeys { !under(it, p) }, bin = d.bin.filterNot { under(it.folder, p) }))
                purge = null
            }) { purge = null }
        }
        if (doomed.isNotEmpty()) Confirm("Delete ${doomed.size} item(s) for ever?", "Delete", {
            commit(d.copy(bin = d.bin - doomed.toSet(), gone = if (doomed === d.bin) emptyMap() else d.gone))
            doomed = emptyList()
        }) { doomed = emptyList() }
    }

    private fun loadSettings() {
        light = ui.getBoolean("light", false)
        folderView = ui.getBoolean("folders", true)
        minutes = ui.getInt("min", 1)
        clipSeconds = ui.getInt("clip", 30)
        inDisplay = ui.getBoolean("indisplay", !packageManager.hasSystemFeature("android.hardware.biometrics.face"))
    }

    private fun applySettings(json: String) {
        if (json.isEmpty()) return
        val j = JSONObject(json)
        val e = ui.edit()
        j.keys().forEach { k ->
            val v = j.get(k)
            if (v is Boolean) e.putBoolean(k, v) else if (v is Int) e.putInt(k, v)
        }
        e.apply()
        loadSettings()
    }

    private fun download(f: Att) {
        if (Build.VERSION.SDK_INT < 29) return toast("Download needs Android 10 or newer")
        val ok = runCatching {
            val values = android.content.ContentValues().apply { put("_display_name", f.name); put("mime_type", f.type) }
            val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            contentResolver.openOutputStream(uri)!!.use { it.write(vault.readFile(f.id)) }
        }.isSuccess
        toast(if (ok) "Saved to Downloads" else "Could not save the file")
    }

    private fun locked(d: Data, path: String) = d.locks.keys.any { under(path, it) && it !in opened }

    @Composable
    private fun Dots(options: List<Pair<String, () -> Unit>>) {
        var on by remember { mutableStateOf(false) }
        Box {
            IconButton({ on = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            DropdownMenu(on, { on = false }) {
                options.forEach { (name, action) -> DropdownMenuItem({ Text(name) }, { on = false; action() }) }
            }
        }
    }

    @Composable
    private fun Ask(title: String, secret: Boolean, close: () -> Unit, ok: (String) -> Boolean) {
        var value by remember { mutableStateOf("") }
        var bad by remember { mutableStateOf(false) }
        AlertDialog(close, { TextButton({ bad = !ok(value) }) { Text("OK") } },
            dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text(title) }, text = {
                Column {
                    Input(value, { value = it }, singleLine = true,
                        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
                    if (bad) Text(if (secret) "Wrong or too short" else "Name not allowed", color = MaterialTheme.colorScheme.error)
                }
            })
    }

    @Composable
    private fun Entry(key: String, image: ImageVector, title: String, sub: String, pinned: Boolean,
                      menu: List<Pair<String, () -> Unit>>, tap: () -> Unit) {
        fun toggle() { sel = if (key in sel) sel - key else sel + key }
        Card(Modifier.fillMaxWidth().combinedClickable(onLongClick = { toggle() }) { if (sel.isEmpty()) tap() else toggle() }) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(if (key in sel) Icons.Rounded.Check else image)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sub, style = MaterialTheme.typography.bodySmall)
                }
                if (pinned) Icon(Icons.Rounded.PushPin, "Pinned", Modifier.size(16.dp))
                if (sel.isEmpty()) Dots(menu)
            }
        }
    }

    @Composable
    private fun Browser(d: Data, query: String, commit: (Data) -> Unit, open: (Item) -> Unit) {
        var moving by remember { mutableStateOf(setOf<String>()) }
        var killing by remember { mutableStateOf(setOf<String>()) }
        var newIn by remember { mutableStateOf<String?>(null) }
        var setFor by remember { mutableStateOf<String?>(null) }
        var ask by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

        // Folder keys start with "F:", item keys are ids
        fun roots(keys: Set<String>) = keys.filter { it.startsWith("F:") }.map { it.drop(2) }
        fun guard(keys: Set<String>, action: () -> Unit) {
            val lock = d.locks.keys.firstOrNull { l -> l !in opened && roots(keys).any { under(l, it) || under(it, l) } }
            if (lock == null) action() else ask = lock to { guard(keys, action) }
        }
        fun enter(path: String) {
            val lock = d.locks.keys.firstOrNull { under(path, it) && it !in opened }
            if (lock == null) cwd = path else ask = lock to { enter(path) }
        }
        fun pin(keys: Set<String>) {
            val ids = keys.map { it.removePrefix("F:") }.toSet()
            commit(d.copy(pins = if (d.pins.containsAll(ids)) d.pins - ids else d.pins + ids))
            sel = emptySet()
        }
        fun folderMenu(p: String): List<Pair<String, () -> Unit>> {
            val k = setOf("F:$p")
            val list = mutableListOf<Pair<String, () -> Unit>>(
                (if (p in d.pins) "Unpin" else "Pin") to { pin(k) },
                "New folder inside" to { guard(k) { newIn = p } },
                (if (p in d.locks) "Remove password" else "Set password") to {
                    if (p in d.locks) ask = p to { commit(d.copy(locks = d.locks - p)) } else setFor = p
                })
            if (p != "General") {
                list.add("Move" to { guard(k) { moving = k } })
                list.add("Delete" to { guard(k) { killing = k } })
            }
            return list
        }

        val favs = cwd == "*"
        val flat = !folderView || query.isNotEmpty() || favs
        val folders = if (flat) emptyList() else d.folders.flatMap { parents(it) }.distinct()
            .filter { it.substringBeforeLast('/', "") == cwd }.sortedWith(compareBy({ it !in d.pins }, { it.lowercase() }))
        val shown = d.items.filter { i ->
            !locked(d, i.folder) && i.title.contains(query, true) &&
                (if (favs) i.fav else if (flat) cwd == "" || under(i.folder, cwd) else i.folder == cwd)
        }.sortedWith(compareBy({ it.id !in d.pins }, { it.title.lowercase() }))

        if (sel.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${sel.size} selected", Modifier.weight(1f))
            IconButton({ pin(sel) }) { Icon(Icons.Rounded.PushPin, "Pin") }
            IconButton({ guard(sel) { moving = sel } }) { Icon(Icons.Rounded.DriveFileMove, "Move") }
            IconButton({ guard(sel) { killing = sel } }) { Icon(Icons.Rounded.Delete, "Delete") }
            IconButton({ sel = emptySet() }) { Icon(Icons.Rounded.Close, "Cancel") }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            if (cwd != "") IconButton({ cwd = cwd.substringBeforeLast('/', "") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(if (favs) "Favourites" else cwd.ifEmpty { "All folders" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton({ cwd = "*" }) { Icon(Icons.Rounded.Star, "Favourites") }
            if (!favs) Dots(if (cwd == "") listOf("New folder" to { newIn = "" }) else folderMenu(cwd))
        }
        if (!folderView) Chips(listOf("All") + d.folders, cwd.ifEmpty { "All" }) { if (it == "All") cwd = "" else enter(it) }
        if (folders.isEmpty() && shown.isEmpty()) Text("Nothing here yet.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 88.dp)) {
            items(folders) { p ->
                Entry("F:$p", if (p in d.locks) Icons.Rounded.Lock else Icons.Rounded.Folder, p.substringAfterLast('/'),
                    if (locked(d, p)) "Protected" else "${d.items.count { under(it.folder, p) }} items", p in d.pins, folderMenu(p)) { enter(p) }
            }
            items(shown, key = { it.id }) { i ->
                Entry(i.id, icon(i.type), i.title, "${i.type} · ${i.folder}", i.id in d.pins, listOf(
                    (if (i.id in d.pins) "Unpin" else "Pin") to { pin(setOf(i.id)) },
                    (if (i.fav) "Remove favourite" else "Add favourite") to {
                        commit(d.copy(items = d.items.map { if (it.id == i.id) it.copy(fav = !it.fav) else it }))
                    },
                    "Copy secret" to { i.fields.firstOrNull { it.secret && it.value.isNotEmpty() }?.let { copy(it.value) } ?: Unit },
                    "Move" to { moving = setOf(i.id) },
                    "Delete" to { killing = setOf(i.id) })) { open(i) }
            }
        }

        if (killing.isNotEmpty()) Confirm("Move ${killing.size} to the Recycle bin?", "Move", {
            commit(d.delete(roots(killing), killing))
            if (roots(killing).any { under(cwd, it) }) cwd = ""
            killing = emptySet()
            sel = emptySet()
        }) { killing = emptySet() }
        if (moving.isNotEmpty()) {
            val from = roots(moving)
            val targets = (listOf("") + d.folders).filter { t ->
                !locked(d, t) && from.none { under(t, it) } && (t != "" || moving.all { it.startsWith("F:") })
            }
            AlertDialog({ moving = emptySet() }, {}, title = { Text("Move to") }, text = {
                LazyColumn {
                    items(targets) { t ->
                        TextButton({
                            commit(d.move(from, moving, t))
                            moving = emptySet()
                            sel = emptySet()
                            cwd = ""
                        }) { Text(t.ifEmpty { "Top level" }) }
                    }
                }
            })
        }
        newIn?.let { parent ->
            Ask("New folder", false, { newIn = null }) { typed ->
                val n = typed.trim()
                val path = if (parent.isEmpty()) n else "$parent/$n"
                if (n.isEmpty() || "/" in n || n == "All" || n == "*" || path in d.folders) false
                else { commit(d.copy(folders = d.folders + path, gone = d.gone - path)); newIn = null; true }
            }
        }
        setFor?.let { p ->
            Ask("Folder password (4+ characters)", true, { setFor = null }) { pw ->
                if (pw.length < 4) false
                else {
                    commit(d.copy(locks = d.locks + (p to vault.makeLock(pw))))
                    opened = opened - p
                    if (under(cwd, p)) cwd = p.substringBeforeLast('/', "")
                    setFor = null
                    true
                }
            }
        }
        ask?.let { (p, then) ->
            Ask("Password for ${p.substringAfterLast('/')}", true, { ask = null }) { pw ->
                val lock = d.locks[p]
                if (lock != null && !vault.checkLock(pw, lock)) false
                else { opened = opened + p; ask = null; then(); true }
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
                                outgoing = withContext(Dispatchers.IO) { File(cacheDir, "out.kyr").also { vault.exportBackup(d.copy(settings = JSONObject(ui.all - "indisplay").toString()), pass, it) } }
                                pickedAt = SystemClock.elapsedRealtime()
                                saver.launch("Keyora-${java.time.LocalDate.now()}.kyr")
                            } else {
                                val bytes = incoming!!
                                merge(withContext(Dispatchers.Default) { vault.readBackup(bytes, pass) })
                            }
                            close()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { msg = if (export) "Export failed. Check free storage." else "Wrong password or not a Keyora backup"; busy = false }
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
