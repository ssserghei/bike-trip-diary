package md.serghei.tripdiary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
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
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

@Composable
fun MapScreen(state: AppState) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf<Entry?>(null) }
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    var showLegend by remember { mutableStateOf(false) }
    var fitted by remember { mutableStateOf(state.mapLat != null) }
    var follow by remember { mutableStateOf(Recorder.active) }
    val scope = rememberCoroutineScope()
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
            state.save(Entry(type = EntryType.NOTE, lat = loc?.latitude, lon = loc?.longitude, photos = listOf(ph.path)))
            state.message = "📷 Фото сохранено на карте"
        }
    }

    val mapView = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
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
    val myLocation = remember { MyLocationNewOverlay(GpsMyLocationProvider(ctx), mapView) }
    val icons = remember { HashMap<EntryType, Drawable>() }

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

    // Rebuild overlays whenever the data changes
    LaunchedEffect(state.version, state.colorBySurface) {
        val overlays = ArrayList<Overlay>()
        overlays += MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean { selected = null; return false }
            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p != null) state.editing = Entry(type = EntryType.POI, lat = p.latitude, lon = p.longitude)
                return true
            }
        })
        val allPoints = ArrayList<GeoPoint>()
        val visibleTracks = state.tracks.filter { it.visible }
        val marks = Road.marks(state.entries)
        for (t in visibleTracks) {
            // The track being recorded is drawn by the live line instead
            if (Recorder.active && !Recorder.paused && t.id == Recorder.trackId) continue
            val p = state.points(t.id)
            val plan = t.kind == TrackKind.PLAN
            val runs = when {
                plan -> Geo.splitBySeg(p, Geo.PLAN_COLOR)
                state.colorBySurface -> Geo.surfaceRuns(p, marks)
                else -> Geo.speedRuns(p)
            }
            for (r in runs) {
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
        val visibleIds = visibleTracks.map { it.id }.toSet()
        for (e in state.entries) {
            val lat = e.lat ?: continue
            val lon = e.lon ?: continue
            if (e.imported && e.trackId !in visibleIds) continue
            val m = Marker(mapView)
            m.position = GeoPoint(lat, lon)
            m.icon = icons.getOrPut(e.type) { markerIcon(ctx, e.type) }
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.infoWindow = null
            m.setOnMarkerClickListener { _, _ -> selected = e; true }
            overlays += m
            if (!e.imported) allPoints += m.position
        }
        if (Recorder.active && !Recorder.paused) overlays += liveLine
        overlays += myLocation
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

    LaunchedEffect(Recorder.liveVersion) {
        val live = Recorder.live
        if (live.size < liveDrawn || liveDrawn == 0) liveLine.setPoints(ArrayList(live))
        else for (i in liveDrawn until live.size) liveLine.addPoint(live[i])
        liveDrawn = live.size
        if (follow && live.isNotEmpty()) mapView.controller.animateTo(live.last())
        mapView.invalidate()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        RecordPanel(state, follow, onFollow = { follow = it }, modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 8.dp, end = 64.dp))

        // Right side: map buttons
        Column(
            Modifier.align(Alignment.TopEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SmallFloatingActionButton(onClick = {
                val me = myLocation.myLocation
                if (me != null) mapView.controller.animateTo(me, 16.0, 600L)
                else state.message = "Жду сигнал GPS…"
            }) { Text("◎", fontSize = 20.sp) }
            SmallFloatingActionButton(onClick = {
                val pts = ArrayList<GeoPoint>()
                state.entries.filter { !it.imported && it.hasLocation }.forEach { pts += GeoPoint(it.lat!!, it.lon!!) }
                if (pts.size < 2) state.message = "Пока нечего показывать целиком"
                else mapView.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(pts), true, 60)
            }) { Text("⤢", fontSize = 20.sp) }
            SmallFloatingActionButton(onClick = { showLegend = !showLegend }) { Text("🎨", fontSize = 18.sp) }
            SmallFloatingActionButton(onClick = { state.colorBySurface = !state.colorBySurface }) {
                Text(if (state.colorBySurface) "🛣" else "⚡", fontSize = 18.sp)
            }
        }

        if (showLegend) {
            Card(Modifier.align(Alignment.CenterStart).padding(10.dp)) {
                Column(Modifier.padding(10.dp)) {
                    if (state.colorBySurface) {
                        Text("Покрытие (кнопка ⚡/🛣)", fontWeight = FontWeight.Bold)
                        Road.colors.forEach { (name, c) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp, 6.dp).background(Color(c)))
                                Text("  $name", fontSize = 13.sp)
                            }
                        }
                    } else {
                        Text("Скорость, км/ч (кнопка ⚡/🛣)", fontWeight = FontWeight.Bold)
                        Geo.speedBands.forEach { b ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp, 6.dp).background(Color(b.color)))
                                Text("  " + b.label, fontSize = 13.sp)
                            }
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
                    Text("Долгий тап по карте — метка в этом месте", fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        val sel = selected
        if (sel != null) {
            Card(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)) {
                EntryDetails(sel, onPhoto = { viewPhoto = it }) {
                    TextButton(onClick = { state.editing = sel; selected = null }) { Text("Изменить") }
                    TextButton(onClick = { selected = null }) { Text("Закрыть") }
                }
            }
        } else {
            // Quick add at the current position
            Row(
                Modifier.align(Alignment.BottomStart).padding(10.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(24.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
            ) {
                TextButton(onClick = {
                    val uri = Photos.newGalleryUri(ctx)
                    if (uri == null) state.message = "Не удалось создать файл для фото"
                    else { pendingCamera = uri; camera.launch(uri) }
                }) { Text("📷", fontSize = 22.sp) }
                TextButton(onClick = {
                    val loc = Recorder.lastLocation
                    state.editing = Entry(type = EntryType.NOTE, lat = loc?.latitude, lon = loc?.longitude)
                }) { Text("📝", fontSize = 22.sp) }
                listOf(EntryType.FOOD, EntryType.WATER, EntryType.EXPENSE, EntryType.SPRING, EntryType.CAMP,
                    EntryType.DANGER).forEach { t ->
                    TextButton(onClick = { state.editing = Entry(type = t) }) { Text(t.emoji, fontSize = 22.sp) }
                }
            }
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}

/** Text block describing one entry, used on the map and in lists. */
@Composable
fun EntryDetails(e: Entry, onPhoto: (String) -> Unit, actions: @Composable () -> Unit = {}) {
    Column(Modifier.padding(12.dp)) {
        Text("${e.type.emoji} ${e.displayTitle()}", style = MaterialTheme.typography.titleMedium)
        val line = buildList {
            if (e.sub.isNotBlank() && e.sub != e.title) add(e.sub)
            if (e.time > 0 && !e.imported) add(Fmt.dateTime(e.time))
            e.kcal?.let { add("$it ккал") }
            e.waterMl?.let { add("$it мл") }
            e.price?.let { add(Money.fmt(it) + " " + e.currency) }
            if (e.imported) add("из GPX")
        }.joinToString(" · ")
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium)
        if (e.place.isNotBlank()) Text("🏪 " + e.place, style = MaterialTheme.typography.bodyMedium)
        if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodySmall)
        if (e.photos.isNotEmpty()) {
            Row(
                Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                e.photos.forEach { p -> Thumb(p, 88) { onPhoto(p) } }
            }
        }
        Row { actions() }
    }
}

private fun markerIcon(ctx: Context, type: EntryType): Drawable {
    val d = ctx.resources.displayMetrics.density
    val size = (30 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = type.color }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2 * d
    }
    val r = size / 2f - 2 * d
    c.drawCircle(size / 2f, size / 2f, r, fill)
    c.drawCircle(size / 2f, size / 2f, r, stroke)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * d; textAlign = Paint.Align.CENTER }
    val y = size / 2f - (text.ascent() + text.descent()) / 2
    c.drawText(type.emoji, size / 2f, y, text)
    return BitmapDrawable(ctx.resources, bmp)
}
