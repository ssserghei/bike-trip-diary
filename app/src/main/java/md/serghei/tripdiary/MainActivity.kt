package md.serghei.tripdiary

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
            // Keep up to ~1.5 GB of map tiles so that areas viewed online work offline
            tileFileSystemCacheMaxBytes = 1500L * 1024 * 1024
            tileFileSystemCacheTrimBytes = 1200L * 1024 * 1024
        }
        state = AppState(this)
        Hero.load(this)
        Sfx.init(this)
        Party.load(this)
        Box.ready(this)
        Drops.load(this)
        Squad.load(this)
        Lang.load(this)
        org.osmdroid.mapsforge.MapsForgeTileSource.createInstance(application)
        // The map view already stretches 256 px tiles to the screen density; without this Mapsforge
        // enlarges labels and lines by the density as well, and they come out several times too big
        org.mapsforge.map.model.DisplayModel.setDeviceScaleFactor(1f)
        Night.load(this)
        Knowledge.load(this)
        Catalog.load(this)
        Quests.load(this)
        Folder.load(this)
        ExcelSync.load(this)
        handleIntent(intent)
        enableEdgeToEdge()
        setContent { App(state) }
    }

    override fun onStart() { super.onStart(); Near.acquire(this, "ui"); ExcelSync.visits++ }
    override fun onStop() { super.onStop(); Near.release("ui"); ExcelSync.leave(applicationContext, state); Audio.release() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        // A tap on the player in the notification
        if (intent.getBooleanExtra("player", false)) { Audio.page = true; intent.removeExtra("player"); return }
        // A tap on a link to a party
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme?.startsWith("http") == true) {
            Box.parse(this, intent.dataString ?: "")?.let { Box.opened = it }
            intent.action = null
            return
        }
        val uris = ArrayList<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uris += it }
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris += it }
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { uris += it }
        }
        if (uris.isNotEmpty()) state.incoming = uris
        intent.action = null
    }
}

private val tabs = listOf("🗺" to "Карта", "📓" to "Дневник", "🎒" to "Рюкзак", "🧭" to "Впереди", "📊" to "Итоги", "⚙️" to "Ещё")

@Composable
fun App(state: AppState) {
    val ctx = LocalContext.current
    val dark = Night.isDark()
    Night.dark = dark
    val scheme = if (dark) Look.dark else Look.light
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var lastRecorded by remember { mutableStateOf<Long?>(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) {
        state.reload()
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permission.launch(wanted.toTypedArray())
        if (Locator.hasPermission(ctx)) Recorder.restoreIfNeeded(ctx)
    }
    LaunchedEffect(state.incoming) {
        val uris = state.incoming
        if (uris.isEmpty()) return@LaunchedEffect
        state.incoming = emptyList()
        var n = 0
        for (u in uris) {
            val r = runCatching {
                withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { Gpx.parse(it) } }
            }.getOrNull()
            if (r == null || (r.points.size == 0 && r.waypoints.isEmpty())) continue
            state.importGpx(r, "Трек из OsmAnd")
            n++
        }
        state.message = if (n > 0) "Импортировано GPX: $n. Смотри вкладку «Ещё»." else "Не удалось прочитать GPX"
    }
    // When recording pauses or stops, show the saved part of the track everywhere
    LaunchedEffect(Recorder.active, Recorder.paused) {
        lastRecorded?.let { state.forget(it) }
        Recorder.trackId?.let { lastRecorded = it; state.forget(it) }
        state.reload()
        // Daily safety copy; and a fresh one right after a recording ends
        runCatching { Backup.autoBackup(ctx, state, force = !Recorder.active && lastRecorded != null) }
    }
    // Refresh the friends' page when the app is opened, at most every 30 min
    LaunchedEffect(Unit) {
        val s = Publisher.settings(ctx)
        val last = ctx.getSharedPreferences("publish", 0).getLong("lastOk", 0L)
        if (s.enabled && System.currentTimeMillis() - last > 30 * 60_000L) {
            withContext(Dispatchers.IO) { Publisher.publish(ctx.applicationContext) }
        }
    }
    // Party: read the companions' pages every 2 minutes while the app is open, take their gifts
    LaunchedEffect(Unit) {
        while (true) {
            if (Party.mates.isNotEmpty()) {
                val gifts = withContext(Dispatchers.IO) { runCatching { Party.refresh(ctx.applicationContext) }.getOrDefault(emptyList()) }
                for (g in gifts) {
                    state.receive(g)
                    state.message = "🎁 ${g.fromName.ifBlank { g.from }} передал тебе: ${g.emoji} ${g.name} ×${Money.fmt(g.qty)} ${g.unit}"
                    Sfx.play(Sfx.Kind.GET)
                }
            }
            kotlinx.coroutines.delay(120_000L)
        }
    }
    // News about things on the ground: a companion left or took one, or was first to take what we took
    LaunchedEffect(Drops.events) {
        for (e in Drops.events) {
            e.undo?.let { state.unpick(it) }
            e.gift?.let { state.receive(it) }
            Drops.done(e)
            val talk = e.text.startsWith("💬")
            // What happened in the party stays in the chat as a line of its story; words are there already
            if (!talk) Squad.note(ctx, e.text)
            // With the chat open its messages are in sight: no strip over them
            if (!(talk && state.chatOpen)) state.message = e.text
            Sfx.play(if (e.undo != null) Sfx.Kind.FAIL else if (talk) Sfx.Kind.MSG else Sfx.Kind.GET)
        }
    }
    // Items handed over directly by a companion nearby (offline channel)
    LaunchedEffect(Near.inbox) {
        for (g in Near.inbox) {
            state.receive(g)
            Near.taken(g.id)
            state.message = "🎁 ${g.fromName.ifBlank { "Спутник" }} передал тебе: ${g.emoji} ${g.name} ×${Money.fmt(g.qty)} ${g.unit}"
            Sfx.play(Sfx.Kind.GET)
        }
    }
    // Achievements: re-check a few seconds after data changes
    LaunchedEffect(state.version) {
        kotlinx.coroutines.delay(4000)
        Recorder.trackId?.let { state.forget(it) }
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val rates = state.rates
        val fresh = withContext(Dispatchers.Default) {
            val (days, _, total) = computePeriods(own, done) { list -> eur(list, rates) }
            Achievements.update(ctx, AchData(days, total, state.moves, state.items, Party.mates.size, HeartRate.flags(ctx)))
        }
        if (fresh.isNotEmpty()) {
            state.message = "🏆 Достижение: " + fresh.joinToString { "${it.emoji} «${it.title}»" }
            Sfx.play(Sfx.Kind.JOIN)
        }
    }
    // The Excel file: looked at when the app is opened, written after each change in the bag
    LaunchedEffect(ExcelSync.visits) { ExcelSync.visit(ctx.applicationContext, state) }
    LaunchedEffect(state.version, Lang.code) {
        if (state.version == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        ExcelSync.follow(ctx.applicationContext, state)
    }
    // Status and navigation bar icons follow the app's own day/night, not only the phone's
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    // A place asked to be shown is shown on the map, whatever tab was open
    LaunchedEffect(state.lookAt) { if (state.lookAt != null) tab = 0 }
    // «На сколько хватит» at the top of the map opens the bag
    LaunchedEffect(state.openBag) { if (state.openBag) { state.openBag = false; tab = 2 } }
    MaterialTheme(colorScheme = scheme) {
        Box(Modifier.fillMaxSize()) {
            Screens(state, tab, scheme) { tab = it }
            // The party chat takes the whole screen, over any tab
            if (state.chatOpen && Hero.isSet && !Hero.editing && state.editing == null) ChatScreen(state) { state.chatOpen = false }
            if (state.searchOpen && Hero.isSet && !Hero.editing && state.editing == null) SearchScreen(state) { state.searchOpen = false }
            // «Купил в дороге»: from the bag, from «Событие» on the map, from the card of a thing
            state.buy?.takeIf { Hero.isSet && !Hero.editing && state.editing == null }?.let { ask -> BuyScreen(state, ask) { state.buy = null } }
            if (Audio.page && Hero.isSet && !Hero.editing && state.editing == null) AudioScreen(state) { Audio.page = false }
            if (ExcelSync.page && Hero.isSet && !Hero.editing && state.editing == null) ExcelScreen(state) { ExcelSync.page = false }
            ExcelSync.ask?.takeIf { Hero.isSet && !Hero.editing && state.editing == null }?.let { ExcelAsk(state, it) }
            // A link to a party lies over everything; a new player makes their hero first
            if (Hero.isSet && !Hero.editing) JoinSheet(state)
            if (state.inviteOpen && Hero.isSet) InviteSheet(state) { state.inviteOpen = false }
            // «Кто это?» and the card of a new animal lie over any screen
            BeastSheet(state)
            BeastWon(state)
            // Messages of the app: a strip at the top, over every screen
            TopNotes(state, Modifier.align(Alignment.TopCenter))
        }
    }
}

/** Set by the map when its buttons are put away, so that the tabs go too. */
internal var mapClean by mutableStateOf(false)

@Composable
private fun Screens(state: AppState, tab: Int, scheme: androidx.compose.material3.ColorScheme, onTab: (Int) -> Unit) {
        if (!Hero.isSet || Hero.editing) {
            if (Hero.editing) BackHandler { Hero.editing = false }
            Scaffold { pad ->
                Box(Modifier.padding(pad)) {
                    HeroScreen(
                        onDone = { Hero.editing = false },
                        onCancel = if (Hero.isSet) ({ Hero.editing = false }) else null,
                    )
                }
            }
            return
        }
        val editing = state.editing
        if (editing != null) {
            BackHandler { state.editing = null }
            EntryEditor(state, editing)
            return
        }
        if (Knowledge.open) {
            Scaffold { pad ->
                Box(Modifier.padding(pad)) { KnowledgeScreen(state) }
            }
            return
        }
        UpdatePrompt(state)
        TourHost()
        val clean = mapClean && tab == 0
        Scaffold(
            bottomBar = {
                // A clean map: the tabs are put away together with the buttons
                if (clean) return@Scaffold
                Column {
                PlayerStrip()
                // Six named tabs: the standard bar is made for five and cuts the outer ones
                Row(
                    Modifier.fillMaxWidth().background(scheme.surfaceContainer)
                        .windowInsetsPadding(NavigationBarDefaults.windowInsets).height(66.dp).selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { i, (icon, label) ->
                        val on = tab == i
                        Column(
                            Modifier.weight(1f).fillMaxHeight().selectable(selected = on, role = Role.Tab, onClick = { onTab(i) }),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                Modifier.size(52.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) scheme.primary else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) { Text(icon, fontSize = 20.sp) }
                            Text(label, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) scheme.primary else scheme.onSurface)
                        }
                    }
                }
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    0 -> MapScreen(state)
                    1 -> JournalScreen(state)
                    2 -> InventoryScreen(state)
                    3 -> AheadScreen(state)
                    4 -> SummaryScreen(state)
                    else -> TracksScreen(state)
                }
            }
        }
}
