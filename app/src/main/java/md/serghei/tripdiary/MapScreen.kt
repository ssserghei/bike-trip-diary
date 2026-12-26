package md.serghei.tripdiary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/**
 * The map keeps the owner in the middle: «◎» or the start of a recording switches it on, a finger that drags the map
 * lets it go. Kept past the screen, so that coming back from another tab does not undo the choice; null = not chosen
 * yet, the map follows while a recording runs.
 */
private var followMe by mutableStateOf<Boolean?>(null)

@Composable
fun MapScreen(state: AppState) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf<Entry?>(null) }
    var dropSel by remember { mutableStateOf<Drop?>(null) }
    var pin by remember { mutableStateOf<GeoPoint?>(null) }
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    var showLegend by remember { mutableStateOf(false) }
    var viewSheet by remember { mutableStateOf(false) }
    var along by remember { mutableStateOf<Long?>(null) }
    var freeTop by remember { mutableIntStateOf(0) }
    var showReport by remember { mutableStateOf(false) }
    // Stretch A–B picked on a recorded track
    var segMode by remember { mutableStateOf(false) }
    var segA by remember { mutableStateOf<Pick?>(null) }
    var segPeriod by remember { mutableStateOf<Period?>(null) }
    var fitted by remember { mutableStateOf(state.mapLat != null) }
    val follow = followMe ?: Recorder.active
    val scope = rememberCoroutineScope()
    // Companions standing in one place (a touched bubble), a place asked to be shown, SOS of the clean map
    var crowd by remember { mutableStateOf<List<MatePin>?>(null) }
    var spot by remember { mutableStateOf<GeoPoint?>(null) }
    var sos by remember { mutableStateOf(false) }
    // A clean map: one touch on an empty place puts every button away, the next one brings them back
    val clean = mapClean && !segMode
    androidx.activity.compose.BackHandler(enabled = mapClean) { mapClean = false }
    DisposableEffect(Unit) { onDispose { mapClean = false } }
    fun toggleClean() {
        mapClean = !mapClean
        if (!mapClean) return
        val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val n = p.getInt("clean_hints", 0)
        if (n < 3) { p.edit().putInt("clean_hints", n + 1).apply(); state.say("Коснись карты, и кнопки вернутся") }
    }
    val liveLine = remember {
        Polyline().apply {
            outlinePaint.color = 0xFFE53935.toInt()
            outlinePaint.strokeWidth = 7f * ctx.resources.displayMetrics.density
            outlinePaint.strokeCap = Paint.Cap.ROUND
            infoWindow = null
            setOnClickListener { _, _, _ -> false }
        }
    }
    var liveDrawn by remember { mutableIntStateOf(0) }
    val segLine = remember {
        Polyline().apply {
            outlinePaint.color = 0xCCFFEB3B.toInt()
            outlinePaint.strokeWidth = 16f * ctx.resources.displayMetrics.density
            outlinePaint.strokeCap = Paint.Cap.ROUND
            infoWindow = null
            setOnClickListener { _, _, _ -> false }
        }
    }

    val mapView = remember {
        MapView(ctx).apply {
            setTileSource(MapLayers.base(state.mapBase))
            if (state.mapBase.kind != null) MapLayers.apply(this, state.mapBase, ctx)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            val lat = state.mapLat; val lon = state.mapLon
            if (lat != null && lon != null) {
                controller.setZoom(state.mapZoom)
                controller.setCenter(GeoPoint(lat, lon))
            } else {
                val last = Locator.lastKnown(ctx)
                controller.setZoom(if (last != null) 13.0 else 8.0)
                controller.setCenter(if (last != null) GeoPoint(last.latitude, last.longitude) else GeoPoint(47.01, 28.86))
            }
        }
    }
    val myLocation = remember {
        MyLocationNewOverlay(GpsMyLocationProvider(ctx), mapView).apply {
            // Me: a blue dot, with a beak towards where I am going. The party's icons are for the others
            setPersonIcon(meDot(ctx, false)); setPersonAnchor(0.5f, 0.5f)
            setDirectionIcon(meDot(ctx, true)); setDirectionAnchor(0.5f, 0.5f)
        }
    }
    fun whereAmI() = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 600_000 } ?: Locator.lastKnown(ctx)
    val matesOverlay = remember {
        MatesOverlay(
            ctx,
            onTap = { pins -> if (pins.size == 1) state.say(pinText(pins[0], whereAmI())) else crowd = pins },
            onChip = { pins -> mapView.controller.animateTo(GeoPoint(pins[0].lat, pins[0].lon), maxOf(mapView.zoomLevelDouble, 14.0), 700L) },
        )
    }
    matesOverlay.me = { myLocation.myLocation ?: whereAmI()?.let { GeoPoint(it.latitude, it.longitude) } }
    // Companions move, come into reach and their places grow old: the icons follow
    LaunchedEffect(Party.mates, Near.status) {
        while (true) {
            matesOverlay.pins = matePins()
            mapView.invalidate()
            kotlinx.coroutines.delay(30_000)
        }
    }
    LaunchedEffect(freeTop, clean) {
        val d = ctx.resources.displayMetrics.density
        matesOverlay.keepOff = if (clean) android.graphics.RectF(0f, 46 * d, 0f, 0f) else android.graphics.RectF(0f, freeTop.toFloat(), 62 * d, 112 * d)
        mapView.invalidate()
    }
    // A place sent in the chat: the map goes there and marks it until the next touch
    LaunchedEffect(state.lookAt) {
        val p = state.lookAt ?: return@LaunchedEffect
        state.lookAt = null
        spot = p
        followMe = false
        mapView.controller.animateTo(p, maxOf(mapView.zoomLevelDouble, 15.0), 700L)
    }
    // A place from the search: a town is shown whole, a shop with the streets around it
    LaunchedEffect(state.goFound) {
        val f = state.found
        if (!state.goFound || f == null) return@LaunchedEffect
        state.goFound = false
        followMe = false; selected = null; spot = null
        mapView.controller.animateTo(GeoPoint(f.lat, f.lon), when (f.rank) { 5 -> 12.0; 4 -> 13.0; 0 -> 17.0; else -> 14.5 }, 700L)
    }
    val icons = remember { HashMap<String, Drawable>() }
    // The panel of marks, and what a touch on a mark does while it asks for touches
    var touch by remember { mutableStateOf(TouchMode.OPEN) }
    val touched by androidx.compose.runtime.rememberUpdatedState<(Entry) -> Unit> { e ->
        val f = if (state.searchOpen) state.typed.getOrNull((-e.id - 1).toInt()) else null
        when {
            f != null -> { state.show(f); state.searchOpen = false }
            segMode || touch == TouchMode.OPEN -> selected = e
            touch == TouchMode.PIN -> state.pin(listOf(e), !e.pinned)
            e.imported -> state.erase(listOf(e), one = true)
            else -> state.say("Это твоя запись. Её можно удалить в дневнике")
        }
    }
    val marksOverlay = remember {
        MarksOverlay(ctx, icon = { e ->
            if (e.type == EntryType.BEAST) beastIcon(ctx, e)
            else icons.getOrPut(e.markEmoji + e.markColor + e.pinned) { markerIcon(ctx, e.markEmoji, e.markColor, e.pinned) }
        }) { touched(it) }
    }
    androidx.activity.compose.BackHandler(enabled = (state.marksOpen || selected != null) && !mapClean) {
        // One step at a time: the card, then the touches, then the panel
        if (selected != null) selected = null else if (touch != TouchMode.OPEN) touch = TouchMode.OPEN else state.marksOpen = false
    }
    fun area() = mapView.boundingBox.let { Area(it.latSouth, it.lonWest, it.latNorth, it.lonEast) }
    // The places of the chosen kind follow the map: a moment after it stops, the new piece is filled
    DisposableEffect(mapView) {
        val l = org.osmdroid.events.DelayedMapListener(object : org.osmdroid.events.MapListener {
            override fun onScroll(e: org.osmdroid.events.ScrollEvent?): Boolean { state.lookHere(area(), ask = false); return false }
            override fun onZoom(e: org.osmdroid.events.ZoomEvent?): Boolean { state.lookHere(area(), ask = false); return false }
        }, 350)
        mapView.addMapListener(l)
        onDispose { mapView.removeMapListener(l) }
    }
    LaunchedEffect(OfflineMaps.version) { kotlinx.coroutines.delay(600); state.lookHere(area(), ask = false) }
    LaunchedEffect(state.liveWanted) { if (state.liveWanted) { state.liveWanted = false; state.lookHere(area(), ask = true) } }
    // The map goes to what was typed: the nearest of the found places, all that lie together with it, between the list and the keyboard
    LaunchedEffect(state.typed) {
        val first = state.typed.firstOrNull() ?: return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        followMe = false
        val l = state.typed.take(8).filter { Geo.dist(first.lat, first.lon, it.lat, it.lon) < 20_000 }
        if (l.size == 1) { mapView.controller.animateTo(GeoPoint(first.lat, first.lon), if (first.rank > 0) 12.5 else 16.0, 500L); return@LaunchedEffect }
        val n = l.maxOf { it.lat }; val s = l.minOf { it.lat }; val more = maxOf(n - s, 0.002) * 2
        mapView.zoomToBoundingBox(BoundingBox(n + more, l.maxOf { it.lon }, s - more, l.minOf { it.lon }), true, (50 * ctx.resources.displayMetrics.density).toInt(), 16.5, 500L)
    }
    // Only the marks: a touch on a kind must not draw all the routes anew
    LaunchedEffect(state.version, state.hidden, state.focus, state.nearby, state.searchOpen, state.typed) {
        val typed = if (state.searchOpen) state.typed.mapIndexed { i, f ->
            Entry(id = -1L - i, type = PlaceKind.ofSub(f.sub)?.type ?: EntryType.POI, sub = f.sub, title = f.title(), lat = f.lat, lon = f.lon, place = Pois.MARK, imported = true)
        } else emptyList()
        marksOverlay.show(typed.ifEmpty { marksShown(state.entries, state.tracks.filter { it.visible }.map { it.id }.toSet(), state.focus, state.hidden, state.nearby) })
        mapView.invalidate()
    }

    fun pickSegment(p: GeoPoint) {
        scope.launch {
            var best: Pick? = null
            for (t in state.tracks) {
                if (!t.visible || t.kind != TrackKind.DONE) continue
                val pts = state.points(t.id)
                if (!pts.hasTime) continue
                for (i in 0 until pts.size) {
                    val d = Geo.dist(p.latitude, p.longitude, pts.lat[i], pts.lon[i])
                    if (best == null || d < best.dist) best = Pick(t.id, i, pts.time[i], d)
                }
            }
            val b = best
            if (b == null || b.dist > 400) {
                state.message = "Тапни ближе к записанному треку"
                return@launch
            }
            val a = segA
            if (a == null) {
                segA = b
                val pts = state.points(b.trackId)
                segLine.setPoints(listOf(GeoPoint(pts.lat[b.index], pts.lon[b.index]), GeoPoint(pts.lat[b.index], pts.lon[b.index])))
                mapView.invalidate()
                state.message = "Начало отмечено. Теперь тапни конец отрезка"
                return@launch
            }
            val from = minOf(a.time, b.time); val to = maxOf(a.time, b.time)
            // Highlight the stretch on every recorded track between the two moments
            val line = ArrayList<GeoPoint>()
            for (t in state.tracks) {
                if (t.kind != TrackKind.DONE) continue
                val pts = state.points(t.id)
                for (i in 0 until pts.size) if (pts.time[i] in from..to) line += GeoPoint(pts.lat[i], pts.lon[i])
            }
            segLine.setPoints(line)
            mapView.invalidate()
            val own = state.entries.filter { !it.imported }
            val done = state.donePoints()
            val rates = state.rates
            segPeriod = withContext(Dispatchers.Default) { segmentPeriod(own, done, from, to, rates) }
            segA = null
        }
    }

    // Quick photo: camera straight away, saved as a note at the current point
    var pendingCamera by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCamera ?: return@rememberLauncherForActivityResult
        pendingCamera = null
        if (!ok) { Photos.deleteGalleryUri(ctx, uri); return@rememberLauncherForActivityResult }
        scope.launch {
            val ph = Photos.import(ctx, uri) ?: return@launch
            val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 120_000 }
                ?: Locator.current(ctx)
            val e = Entry(type = EntryType.NOTE, lat = loc?.latitude, lon = loc?.longitude, photos = listOf(ph.path))
            val id = state.save(e)
            state.say("Фото на карте", photo = e.copy(id = id))
        }
    }


    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        fun resume() {
            mapView.onResume()
            if (Locator.hasPermission(ctx)) myLocation.enableMyLocation()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resume()
                Lifecycle.Event.ON_PAUSE -> { myLocation.disableMyLocation(); mapView.onPause() }
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) resume()
        onDispose {
            lifecycle.removeObserver(observer)
            state.mapLat = mapView.mapCenter.latitude
            state.mapLon = mapView.mapCenter.longitude
            state.mapZoom = mapView.zoomLevelDouble
            myLocation.disableMyLocation()
            mapView.onPause()
            mapView.onDetach()
        }
    }

    val reliefLayer = remember(state.relief) { MapLayers.reliefOverlay(ctx, state.relief) }
    DisposableEffect(reliefLayer) { onDispose { reliefLayer?.onDetach(mapView) } }
    // At night the street map is shown inverted; satellite pictures stay as they are
    LaunchedEffect(Night.dark, state.mapBase) {
        mapView.overlayManager.tilesOverlay.setColorFilter(
            if (Night.dark && state.mapBase != MapBase.SAT) org.osmdroid.views.overlay.TilesOverlay.INVERT_COLORS else null)
        mapView.invalidate()
    }
    // Rebuild overlays whenever the data changes
    LaunchedEffect(state.version, state.trackStyle, state.relief, Party.mates, Drops.mine, Drops.theirs, pin, spot, state.found, Squad.meet, Squad.meets) {
        val overlays = ArrayList<Overlay>()
        // Height tint lies right on the base map, under tracks and markers
        reliefLayer?.let { overlays += it }
        matesOverlay.arrows = state.found == null
        overlays += MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                if (segMode && p != null) { pickSegment(p); return true }
                when {
                    selected != null -> selected = null
                    spot != null -> spot = null
                    state.found != null -> state.found = null
                    // While the panel is open, a miss must not put it away
                    state.searchOpen -> state.searchOpen = false
                    state.marksOpen -> {}
                    else -> toggleClean()
                }
                return false
            }
            override fun longPressHelper(p: GeoPoint?): Boolean {
                // A pin and a short menu; things are added with the big buttons, not here
                if (p != null) pin = p
                return true
            }
        })
        val allPoints = ArrayList<GeoPoint>()
        val visibleTracks = state.tracks.filter { it.visible }
        val marks = Road.marks(state.entries)
        for (t in visibleTracks) {
            // The track being recorded: take what is saved so far; the live line adds the newest points
            if (t.id == Recorder.trackId) state.forget(t.id)
            val p = state.points(t.id)
            val plan = t.kind == TrackKind.PLAN
            val style = state.trackStyle
            val runs = when {
                plan -> Geo.splitBySeg(p, Geo.PLAN_COLOR)
                style == TrackStyle.SURFACE -> Geo.surfaceRuns(p, marks)
                style == TrackStyle.SPEED -> Geo.speedRuns(p)
                style == TrackStyle.ELE -> Geo.bandRuns(p, Geo.eleBands) { p.ele[it] }
                style == TrackStyle.GRADE -> { val g = Geo.grades(p); Geo.bandRuns(p, Geo.gradeBands) { g[it] } }
                !p.hasTime -> Geo.splitBySeg(p, Geo.NO_TIME_COLOR)
                style == TrackStyle.DAYS -> {
                    val zone = Fmt.zone
                    Geo.bandRuns(p, Geo.dayColors.mapIndexed { i, c -> Geo.Band(i + 1.0, c, "") }) {
                        (java.time.Instant.ofEpochMilli(p.time[it]).atZone(zone).toLocalDate().toEpochDay() % Geo.dayColors.size).toDouble()
                    }
                }
                style == TrackStyle.HOURS -> {
                    val zone = Fmt.zone
                    Geo.bandRuns(p, Geo.hourBands) { java.time.Instant.ofEpochMilli(p.time[it]).atZone(zone).hour.toDouble() }
                }
                else -> {
                    val hr = style == TrackStyle.HR
                    val (ts, vs) = withContext(Dispatchers.IO) {
                        state.db.samples(if (hr) "hr" else "temp", p.time[0] - 3_600_000, p.time[p.size - 1] + 3_600_000)
                    }
                    Geo.bandRuns(p, if (hr) Geo.hrBands else Geo.tempBands) {
                        Geo.sampleAt(ts, vs, p.time[it], if (hr) 60_000 else 2_700_000)
                    }
                }
            }
            for (r in runs) {
                if (!plan) {
                    // Dark casing so that pale surface colours stay visible on the map
                    val casing = Polyline()
                    casing.setPoints((r.from..r.to).map { GeoPoint(p.lat[it], p.lon[it]) })
                    casing.outlinePaint.apply {
                        color = 0x66000000
                        strokeWidth = 10f * ctx.resources.displayMetrics.density
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    casing.infoWindow = null
                    casing.setOnClickListener { _, _, _ -> false }
                    overlays += casing
                }
                val line = Polyline()
                line.setPoints((r.from..r.to).map { GeoPoint(p.lat[it], p.lon[it]) })
                line.outlinePaint.apply {
                    color = r.color
                    strokeWidth = (if (plan) 5f else 7f) * ctx.resources.displayMetrics.density
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    if (plan) pathEffect = DashPathEffect(floatArrayOf(24f, 16f), 0f)
                }
                line.infoWindow = null
                line.setOnClickListener { _, _, _ -> false }
                overlays += line
            }
            val step = maxOf(1, p.size / 200)
            for (i in 0 until p.size step step) allPoints += GeoPoint(p.lat[i], p.lon[i])
        }
        overlays += marksOverlay
        state.entries.forEach { if (!it.imported && it.hasLocation) allPoints += GeoPoint(it.lat!!, it.lon!!) }
        state.found?.let { f ->
            val m = Marker(mapView)
            m.position = GeoPoint(f.lat, f.lon)
            m.icon = avatarIcon(ctx, f.kind.emoji, f.name.ifBlank { f.ru }.take(22), 0xFFC62828.toInt())
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.infoWindow = null
            overlays += m
        }
        listOfNotNull(pin, spot).forEach { p ->
            val m = Marker(mapView)
            m.position = p
            m.icon = avatarIcon(ctx, "📍", "", 0xFFC62828.toInt())
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.infoWindow = null
            overlays += m
        }
        // "We meet here" flags, ours and the companions'
        (listOfNotNull(Squad.meet?.let { Hero.name to it }) +
            Squad.meets.mapNotNull { (pid, o) -> Party.mates.firstOrNull { it.pid == pid }?.let { it.label to o } }).forEach { (who, o) ->
            val m = Marker(mapView)
            m.position = GeoPoint(o.optDouble("lat"), o.optDouble("lon"))
            m.icon = avatarIcon(ctx, "🚩", who.take(14), 0xFFAD1457.toInt())
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.infoWindow = null
            m.setOnMarkerClickListener { _, _ -> state.message = "🚩 Встречаемся здесь: $who, ${Fmt.dateTime(o.optLong("t"))}"; true }
            overlays += m
        }
        // Things left on the ground, ours and the companions'
        Drops.all.forEach { d ->
            val m = Marker(mapView)
            m.position = GeoPoint(d.lat, d.lon)
            m.icon = avatarIcon(ctx, d.emoji, d.name.take(14), 0xFF795548.toInt())
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.infoWindow = null
            m.setOnMarkerClickListener { _, _ -> dropSel = d; true }
            overlays += m
        }
        // Companions: the recent track of each in their own colour; the icons are drawn by their own layer
        Party.mates.forEach { mate ->
            if (mate.tail.size < 2) return@forEach
            val line = Polyline()
            line.setPoints(mate.tail.map { GeoPoint(it[0], it[1]) })
            line.outlinePaint.apply {
                color = mateColor(mate)
                strokeWidth = 5f * ctx.resources.displayMetrics.density
                strokeCap = Paint.Cap.ROUND
                pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
            }
            line.infoWindow = null
            line.setOnClickListener { _, _, _ -> false }
            overlays += line
        }
        overlays += segLine
        // Live tail starts at the newest saved point
        val live = Recorder.live
        val from = maxOf(0, live.size - 1)
        liveLine.setPoints(if (live.isEmpty()) emptyList() else ArrayList(live.subList(from, live.size)))
        liveDrawn = live.size
        liveLine.outlinePaint.color = if (state.colorBySurface) Road.color(Recorder.surface) else 0xFFE53935.toInt()
        if (Recorder.active && !Recorder.paused) overlays += liveLine
        overlays += myLocation
        overlays += matesOverlay
        overlays += CopyrightOverlay(ctx)
        mapView.overlays.clear()
        mapView.overlays.addAll(overlays)
        mapView.invalidate()

        if (!fitted && allPoints.size >= 2) {
            fitted = true
            val box = BoundingBox.fromGeoPointsSafe(allPoints)
            if (mapView.width > 0) mapView.zoomToBoundingBox(box, false, 60)
            else mapView.addOnFirstLayoutListener { _, _, _, _, _ -> mapView.zoomToBoundingBox(box, false, 60) }
        }
    }

    // Direction of travel up: the GPS course turns the map while moving; standing still keeps the last direction
    LaunchedEffect(state.headingUp) {
        if (!state.headingUp) { mapView.mapOrientation = 0f; mapView.invalidate(); return@LaunchedEffect }
        while (true) {
            val fix = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 10_000 } ?: myLocation.lastFix
            if (fix != null && fix.hasBearing() && fix.speed > 1.2f) {
                var d = (-fix.bearing - mapView.mapOrientation) % 360f
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                if (Math.abs(d) > 3f) { mapView.mapOrientation = mapView.mapOrientation + d * 0.5f; mapView.invalidate() }
            }
            kotlinx.coroutines.delay(1000)
        }
    }

    LaunchedEffect(Recorder.liveVersion) {
        val live = Recorder.live
        if (live.size < liveDrawn) liveDrawn = 0
        for (i in liveDrawn until live.size) liveLine.addPoint(live[i])
        liveDrawn = live.size
        mapView.invalidate()
    }

    // A finger that drags the map lets it go. A tap and a two-finger zoom do not: the map stays on the owner
    val finger = remember { BooleanArray(1) }
    DisposableEffect(mapView) {
        val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        var x = 0f; var y = 0f; var two = false
        mapView.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { x = ev.x; y = ev.y; two = false; finger[0] = true }
                android.view.MotionEvent.ACTION_POINTER_DOWN -> two = true
                android.view.MotionEvent.ACTION_MOVE ->
                    if (!two && (followMe ?: Recorder.active) && Math.hypot((ev.x - x).toDouble(), (ev.y - y).toDouble()) > slop) followMe = false
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> finger[0] = false
            }
            false
        }
        onDispose { mapView.setOnTouchListener(null) }
    }
    // Following: once a second the map comes back to where the owner is now, recording or not
    LaunchedEffect(follow) {
        while (follow) {
            val at = listOfNotNull(myLocation.lastFix, Recorder.lastLocation).maxByOrNull { it.time }
            if (at != null && !finger[0] && !mapView.isAnimating && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                val c = mapView.mapCenter
                // A step of a few pixels is not worth moving the map for
                val px = org.osmdroid.util.TileSystem.GroundResolution(at.latitude, mapView.zoomLevelDouble)
                if (Geo.dist(c.latitude, c.longitude, at.latitude, at.longitude) > 4 * px) mapView.controller.animateTo(GeoPoint(at.latitude, at.longitude))
            }
            kotlinx.coroutines.delay(1000)
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        if (!clean) RecordPanel(state, onFollow = { followMe = it }, modifier = Modifier.align(Alignment.TopStart), onFreeTop = { freeTop = it })
        else Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // What stays on a clean map: the recording in one red line and a small SOS
            if (Recorder.active) {
                val km = "%.1f".format(Recorder.distM / 1000)
                val kmh = "%.0f".format(if (Recorder.paused) 0.0 else Recorder.speedKmh)
                Text(
                    if (Recorder.paused) "⏸ $km км" else "● $km км · $kmh км/ч", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.shadow(3.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                        .background(if (Recorder.paused) Color(0xFF616161) else Color(0xFFD32F2F)).clickable { mapClean = false }.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            androidx.compose.material3.Text(
                "SOS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.shadow(3.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(Color(0xFFD32F2F))
                    .clickable { sos = true }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        if (sos) SosDialog(state) { sos = false }
        dropSel?.let { d -> DropDialog(state, d) { dropSel = null } }
        pin?.let { p -> PinDialog(state, p, state.found?.takeIf { it.lat == p.latitude && it.lon == p.longitude }?.title().orEmpty()) { pin = null } }
        crowd?.let { list ->
            CrowdSheet(
                list, whereAmI(),
                onPerson = { p -> crowd = null; followMe = false; mapView.controller.animateTo(GeoPoint(p.lat, p.lon), 18.0, 700L) },
                onAll = {
                    crowd = null; followMe = false
                    val pts = matesOverlay.pins.map { GeoPoint(it.lat, it.lon) } + listOfNotNull(whereAmI()?.let { GeoPoint(it.latitude, it.longitude) })
                    val box = BoundingBox.fromGeoPointsSafe(pts)
                    if (box.latitudeSpan < 0.0005 && box.longitudeSpanWithDateLine < 0.0005) mapView.controller.animateTo(pts[0], 17.0, 700L)
                    else mapView.zoomToBoundingBox(box, true, (90 * ctx.resources.displayMetrics.density).toInt())
                },
                onChat = { crowd = null; state.chatOpen = true },
            ) { crowd = null }
        }

        // Right side: only what is needed on the move; the rest is in the «Вид карты» sheet
        if (!clean) Column(
            Modifier.align(Alignment.TopEnd).offset { androidx.compose.ui.unit.IntOffset(0, freeTop) }.padding(top = 10.dp, end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // «◎» brings the map to the owner and keeps it there; yellow while it follows
            MapButton("◎", on = follow) {
                val me = myLocation.myLocation
                if (me != null) mapView.controller.animateTo(me, maxOf(mapView.zoomLevelDouble, 16.0), 600L)
                else state.message = "Жду сигнал GPS…"
                followMe = true
                val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
                val n = p.getInt("follow_hints", 0)
                if (me != null && n < 3) { p.edit().putInt("follow_hints", n + 1).apply(); state.say("◎ Карта идёт за тобой. Сдвинь её пальцем, и она отпустит") }
            }
            MapButton(if (state.headingUp) "🧭" else "N", on = state.headingUp) {
                state.pickHeadingUp(!state.headingUp)
                state.message = if (state.headingUp) "🧭 Карта поворачивается по ходу движения" else "⬆️ Север всегда сверху"
            }
            // The search and the marks. Yellow while the map shows only a part of the marks, with the sign of what it shows
            MapButton(if (state.focus == Focus.ALL) "🔍" else state.focus.emoji, on = state.focus != Focus.ALL || state.marksOpen) {
                state.marksOpen = !state.marksOpen; touch = TouchMode.OPEN
                if (state.marksOpen) { selected = null; state.found = null }
            }
            MapButton("🗺") { viewSheet = true }
            if (Party.mates.isNotEmpty()) Box {
                MapButton("💬") { state.chatOpen = true }
                // How many messages wait unread: a red number on the corner of the button
                if (Squad.unread > 0) androidx.compose.material3.Text(
                    if (Squad.unread > 99) "99+" else Squad.unread.toString(), color = Color.White, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp).clip(CircleShape).background(Color(0xFFD32F2F))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            // Picking a stretch: the way out stays in sight
            if (segMode) MapButton("📏", on = true) {
                segMode = false; segA = null; segPeriod = null
                segLine.setPoints(emptyList()); mapView.invalidate()
            }
        }
        if (viewSheet) MapViewSheet(
            state,
            onBase = { b ->
                val err = MapLayers.apply(mapView, b, ctx)
                if (err != null) state.message = err else state.pickMapBase(b)
                mapView.invalidate()
            },
            onStyle = { state.pickTrackStyle(it); showLegend = true },
            legend = showLegend,
            onLegend = { showLegend = !showLegend },
            onWhole = {
                val pts = ArrayList<GeoPoint>()
                state.entries.filter { !it.imported && it.hasLocation }.forEach { pts += GeoPoint(it.lat!!, it.lon!!) }
                if (pts.size < 2) state.message = "Пока нечего показывать целиком"
                else mapView.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(pts), true, 60)
            },
            onSegment = {
                segMode = true; segA = null; segPeriod = null
                segLine.setPoints(emptyList()); mapView.invalidate()
                state.message = "📏 Тапни на треке начало отрезка, потом конец"
            },
            onMarks = { state.marksOpen = true },
        ) { viewSheet = false }
        along?.let { AlongSheet(state, it) { along = null } }

        if (showLegend) {
            // A tap on the key puts it away
            Card(Modifier.align(Alignment.CenterStart).padding(10.dp).clip(RoundedCornerShape(12.dp)).clickable { showLegend = false }) {
                Column(Modifier.padding(10.dp)) {
                    val style = state.trackStyle
                    Text("${style.emoji} ${style.title}   ✕", fontWeight = FontWeight.Bold)
                    val rows: List<Pair<Int, String>> = when (style) {
                        TrackStyle.SURFACE -> Road.colors.map { (name, c) -> c to name }
                        TrackStyle.SPEED -> Geo.speedBands.map { it.color to it.label }
                        TrackStyle.TEMP -> Geo.tempBands.map { it.color to it.label }
                        TrackStyle.HR -> Geo.hrBands.map { it.color to it.label }
                        TrackStyle.ELE -> Geo.eleBands.map { it.color to it.label }
                        TrackStyle.GRADE -> Geo.gradeBands.map { it.color to it.label }
                        TrackStyle.HOURS -> Geo.hourBands.drop(1).map { it.color to it.label }
                        TrackStyle.DAYS -> emptyList()
                    }
                    rows.forEach { (c, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(18.dp, 6.dp).background(Color(c)))
                            Text("  $label", fontSize = 13.sp)
                        }
                    }
                    if (style == TrackStyle.DAYS) {
                        Row { Geo.dayColors.forEach { Box(Modifier.size(12.dp, 6.dp).background(Color(it))) } }
                        Text("у каждого дня свой цвет", fontSize = 13.sp)
                    }
                    if (style == TrackStyle.TEMP || style == TrackStyle.HR) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(18.dp, 6.dp).background(Color(Geo.NO_DATA_COLOR)))
                            Text("  нет данных датчика", fontSize = 13.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(18.dp, 6.dp).background(Color(Geo.PAUSE_COLOR)))
                        Text("  пауза > 5 мин", fontSize = 13.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(18.dp, 6.dp).background(Color(Geo.PLAN_COLOR)))
                        Text("  план маршрута", fontSize = 13.sp)
                    }
                    if (state.relief != Relief.OFF) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            listOf(0xFF3CBE46, 0xFFA09D3C, 0xFFFF7D32, 0xFFFF3C1E).forEach { Box(Modifier.size(12.dp, 6.dp).background(Color(it))) }
                            Text("  ⛰ 0 → ${state.relief.top} м", fontSize = 13.sp)
                        }
                    }
                    Text("Долгий тап по карте — метка в этом месте", fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        val sel = selected
        val seg = segPeriod
        if (seg != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.6f).padding(10.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Bottom,
            ) {
                PeriodCard(seg, highlight = true, startOpen = true)
                Row(Modifier.background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))) {
                    TextButton(onClick = { segPeriod = null; segLine.setPoints(emptyList()); mapView.invalidate() }) { Text("Новый отрезок") }
                    TextButton(onClick = {
                        segPeriod = null; segMode = false; segLine.setPoints(emptyList()); mapView.invalidate()
                    }) { Text("Закрыть") }
                }
            }
        } else if (sel != null) {
            Card(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)) {
                EntryDetails(sel, onPhoto = { viewPhoto = it }) {
                    if (sel.type == EntryType.NOTE && sel.photos.isNotEmpty() && !sel.imported)
                        TextButton(onClick = { selected = null; Beasts.ask(sel) }) { Text("🐾 Это зверь") }
                    // What the search shows is not written down yet, there is nothing to change
                    if (sel.id >= 0) TextButton(onClick = { state.editing = sel; selected = null }) { Text("Изменить") }
                    PlaceActions(state, sel) { selected = null }
                    TextButton(onClick = { selected = null }) { Text("Закрыть") }
                }
            }
        } else if (state.found != null) {
            val f = state.found!!
            FoundCard(
                state, f, whereAmI()?.let { Geo.dist(it.latitude, it.longitude, f.lat, f.lon) },
                onMore = { pin = GeoPoint(f.lat, f.lon) }, modifier = Modifier.align(Alignment.BottomCenter),
                onList = { SearchMemory.over(mapView.mapCenter.latitude, mapView.mapCenter.longitude); state.searchOpen = true },
            ) { state.found = null }
        } else if (state.searchOpen) {
            // The list of the search is above; the rest of the screen is the map
        } else if (state.marksOpen && !clean) {
            MarksPanel(
                state, touch, onMode = { touch = it }, area = { area() }, here = { whereAmI() },
                onGo = { e -> followMe = false; selected = e; mapView.controller.animateTo(GeoPoint(e.lat!!, e.lon!!), maxOf(mapView.zoomLevelDouble, 15.0), 700L) },
                onMany = {
                    val t = state.tracks.filter { it.visible }.let { l -> l.firstOrNull { it.kind == TrackKind.PLAN } ?: l.lastOrNull() }
                    if (t == null) state.message = "Выбери сверху, что искать: еду, воду, ремонт…" else along = t.id
                },
                onType = { SearchMemory.over(mapView.mapCenter.latitude, mapView.mapCenter.longitude); SearchMemory.move(); state.searchOpen = true },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { state.marksOpen = false; touch = TouchMode.OPEN }
        } else if (!clean) {
            // Waze-style report button and a one-tap camera
            fun takePhoto() {
                val uri = Photos.newGalleryUri(ctx)
                if (uri == null) state.message = "Не удалось создать файл для фото"
                else { pendingCamera = uri; camera.launch(uri) }
            }
            // What is done on the move, in one row under the thumb, big enough for a glove.
            // Eating and drinking is not here any more: at a stop the bag is opened anyway, and it is written down there
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom,
            ) {
                BigRound("📷", "Фото", Color(0xFF6A1B9A)) { takePhoto() }
                BigRound("⚡", "Событие", Color(0xFFFF8F00)) { showReport = true }
            }
            if (showReport) ReportSheet(state, onPhoto = { takePhoto() }, onDismiss = { showReport = false })
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BigRound(emoji: String, label: String?, color: Color, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(64.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(color)
                .combinedClickable(onLongClick = onLong, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(emoji, fontSize = 28.sp) }
        if (label != null) {
            // The word is a part of the button: a finger that lands on it must not fall through to the map
            Text(
                label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
                modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000))
                    .combinedClickable(onLongClick = onLong, onClick = onClick).padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun MapButton(sign: String, on: Boolean = false, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).shadow(4.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
            .background(if (on) Color(0xFFFFEB3B) else MaterialTheme.colorScheme.surface).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(sign, fontSize = if (small) 14.sp else 21.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            color = if (on) Color.Black else MaterialTheme.colorScheme.onSurface)
    }
}

/** Everything about the look of the map in one place, each choice with its name. */
@Composable
private fun MapViewSheet(
    state: AppState, onBase: (MapBase) -> Unit, onStyle: (TrackStyle) -> Unit, legend: Boolean,
    onLegend: () -> Unit, onWhole: () -> Unit, onSegment: () -> Unit, onMarks: () -> Unit, onClose: () -> Unit,
) {
    @Composable
    fun Pick(emoji: String, name: String, on: Boolean, onClick: () -> Unit) = Column(
        Modifier.size(82.dp, 82.dp).clip(RoundedCornerShape(14.dp)).clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(50.dp).clip(RoundedCornerShape(14.dp))
                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) { androidx.compose.material3.Text(emoji, fontSize = 22.sp) }
        Text(name, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, maxLines = 2,
            fontWeight = if (on) FontWeight.Bold else null, modifier = Modifier.padding(top = 2.dp))
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 20.dp)) {
            Text("Вид карты", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("Какая карта", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MapBase.entries.forEach { b ->
                    val name = when (b) { MapBase.OSM -> "Обычная"; MapBase.SAT -> "Со спутника"; MapBase.OFFLINE -> "Без интернета"; MapBase.HIKING -> "Походная" }
                    Pick(b.emoji, name, state.mapBase == b) { onBase(b) }
                }
            }
            MarksChooser(state)
            OutlinedButton(onClick = { onClose(); onMarks() }) { Text("🔍 Еда, вода, ремонт и другие места") }
            Text("Рельеф цветом", fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Relief.entries.forEach { r ->
                    FilterChip(selected = state.relief == r, onClick = { state.pickRelief(r) },
                        label = { Text(if (r == Relief.OFF) "Нет" else "до ${r.top} м") })
                }
            }
            Text("Чем раскрасить пройденный путь", fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TrackStyle.entries.forEach { s -> Pick(s.emoji, s.title.substringBefore(','), state.trackStyle == s) { onStyle(s) } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onClose(); onWhole() }) { Text("⤢ Весь путь") }
                OutlinedButton(onClick = { onClose(); onSegment() }) { Text("📏 Отрезок") }
                OutlinedButton(onClick = { onClose(); onLegend() }) { Text(if (legend) "🎨 Убрать подсказку цветов" else "🎨 Что значат цвета") }
            }
        }
    }
}

/** A recorded track point picked by a tap. */
class Pick(val trackId: Long, val index: Int, val time: Long, val dist: Double)

/** Text block describing one entry, used on the map and in lists. */
@Composable
fun EntryDetails(e: Entry, onPhoto: (String) -> Unit, actions: @Composable () -> Unit = {}) {
    Column(Modifier.padding(12.dp)) {
        Text("${e.markEmoji} ${e.displayTitle()}", style = MaterialTheme.typography.titleMedium)
        val line = buildList {
            if (e.sub.isNotBlank() && e.sub != e.title) add(e.sub)
            if (e.time > 0 && !e.imported) add(Fmt.dateTime(e.time))
            e.kcalText()?.let { add("$it ккал") }
            e.waterMl?.let { add("$it мл") }
            e.qty?.let { add("×" + Money.fmt(it)) }
            e.price?.let { add(Money.fmt(it) + " " + e.currency) }
            if (e.imported) add(if (e.fromOsm) "из OpenStreetMap" else "из GPX")
        }.joinToString(" · ")
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium)
        if (e.place.isNotBlank() && !e.fromOsm) Text("🏪 " + e.place, style = MaterialTheme.typography.bodyMedium)
        if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodySmall)
        if (e.photos.isNotEmpty()) {
            Row(
                Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                e.photos.forEach { p -> Thumb(p, 88) { onPhoto(p) } }
            }
        }
        FlowRow { actions() }
    }
}

private fun markerIcon(ctx: Context, emoji: String, tint: Int, pinned: Boolean = false): Drawable {
    val d = ctx.resources.displayMetrics.density
    val size = ((if (pinned) 33 else 30) * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // A pinned mark wears a golden ring
        color = if (pinned) 0xFFFFC107.toInt() else android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = (if (pinned) 3.5f else 2f) * d
    }
    val r = size / 2f - 2 * d
    c.drawCircle(size / 2f, size / 2f, r, fill)
    c.drawCircle(size / 2f, size / 2f, r, stroke)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * d; textAlign = Paint.Align.CENTER }
    val y = size / 2f - (text.ascent() + text.descent()) / 2
    c.drawText(emoji, size / 2f, y, text)
    return BitmapDrawable(ctx.resources, bmp)
}

private val beastIcons = HashMap<String, Drawable>()

/** An animal met here: its drawing in a white circle, the ring in the colour of its rarity. */
private fun beastIcon(ctx: Context, e: Entry): Drawable = beastIcons.getOrPut(Beasts.pictureOf(e)) {
    val d = ctx.resources.displayMetrics.density
    val size = (36 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val mid = size / 2f; val r = mid - 2 * d
    c.drawCircle(mid, mid, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    Beasts.picture(ctx, Beasts.pictureOf(e))?.let {
        c.drawBitmap(it.asAndroidBitmap(), null, android.graphics.RectF(mid - 11.5f * d, mid - 11.5f * d, mid + 11.5f * d, mid + 11.5f * d),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
    c.drawCircle(mid, mid, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (Beasts.of(e)?.rarity ?: Rarity.COMMON).color; style = Paint.Style.STROKE; strokeWidth = 3 * d
    })
    BitmapDrawable(ctx.resources, bmp)
}

/** A companion on the map: avatar in a coloured circle with the name under it. */
private fun avatarIcon(ctx: Context, avatar: String, name: String, color: Int): Drawable {
    val d = ctx.resources.displayMetrics.density
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * d; textAlign = Paint.Align.CENTER; this.color = android.graphics.Color.WHITE
        isFakeBoldText = true
    }
    val circle = (44 * d).toInt()
    val labelW = (label.measureText(name) + 12 * d).toInt()
    val w = maxOf(circle, labelW)
    val h = circle + (18 * d).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = w / 2f
    val r = circle / 2f - 2 * d
    c.drawCircle(cx, circle / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE })
    c.drawCircle(cx, circle / 2f, r - 3 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24 * d; textAlign = Paint.Align.CENTER }
    c.drawText(avatar, cx, circle / 2f - (emoji.ascent() + emoji.descent()) / 2, emoji)
    if (name.isNotBlank()) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        c.drawRoundRect(cx - labelW / 2f, circle.toFloat(), cx + labelW / 2f, h.toFloat() - 1, 6 * d, 6 * d, bg)
        c.drawText(name, cx, circle + 13 * d, label)
    }
    return BitmapDrawable(ctx.resources, bmp)
}

/** Long press on the map: what to do with this point. Closed without a choice, the pin is gone. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PinDialog(state: AppState, p: GeoPoint, name: String = "", onClose: () -> Unit) {
    val ctx = LocalContext.current
    val loc = Recorder.lastLocation ?: Locator.lastKnown(ctx)
    val dist = loc?.let { Geo.dist(it.latitude, it.longitude, p.latitude, p.longitude) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { if (name.isEmpty()) Text("📍 Точка на карте") else androidx.compose.material3.Text("📍 $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (dist != null) Text(
                    "До точки по прямой: ${Fmt.km(dist)}",
                    fontWeight = FontWeight.Medium,
                )
                Text("Отметить место:", fontSize = 13.sp)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(EntryType.SPRING, EntryType.SHOP, EntryType.CAMP, EntryType.DANGER, EntryType.POI).forEach { t ->
                        androidx.compose.material3.AssistChip(
                            onClick = { state.editing = Entry(type = t, lat = p.latitude, lon = p.longitude, title = name); onClose() },
                            label = { Text("${t.emoji} ${t.label}") },
                        )
                    }
                }
                if (Party.mates.isNotEmpty()) {
                    Button(onClick = {
                        Squad.setMeet(ctx, p.latitude, p.longitude); Near.flush()
                        state.message = "🚩 Встречаемся здесь: флажок увидит весь отряд при ближайшей связи"
                        onClose()
                    }) { Text("🚩 Встречаемся здесь") }
                    if (Squad.meet != null) TextButton(onClick = { Squad.setMeet(ctx, null, null); Near.flush(); onClose() }) { Text("Убрать мой флажок встречи") }
                }
                OutlinedButton(onClick = {
                    val text = (if (name.isEmpty()) "" else "$name\n") + "📍 %.5f, %.5f\nhttps://www.openstreetmap.org/?mlat=%.5f&mlon=%.5f#map=16/%.5f/%.5f".format(
                        java.util.Locale.US, p.latitude, p.longitude, p.latitude, p.longitude, p.latitude, p.longitude)
                    ctx.startActivity(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), null))
                    onClose()
                }) { Text("📨 Отправить точку друзьям") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
