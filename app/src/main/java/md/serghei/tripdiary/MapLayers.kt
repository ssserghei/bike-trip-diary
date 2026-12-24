package md.serghei.tripdiary

import android.content.Context
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.overlay.TilesOverlay

/** Base map under the tracks. */
enum class MapBase(val emoji: String, val title: String) {
    OSM("🗺", "Карта OpenStreetMap"),
    SAT("🛰", "Спутник Sentinel-2 (10 м на точку)"),
    OFFLINE("📴", "Офлайн-карта (файл страны)"),
    HIKING("🥾", "Походная карта без интернета");

    /** Drawn from files on the phone; null for the online ones. */
    val kind: MapKind? get() = when (this) { OFFLINE -> MapKind.PLAIN; HIKING -> MapKind.HIKING; else -> null }
}

/** Elevation tint over the base map: off, or a colour scale up to the given height. */
enum class Relief(val title: String, val top: Int) {
    OFF("Рельеф выключен", 0),
    PLAIN("Рельеф: равнина, до 500 м", 500),
    HILLS("Рельеф: холмы, до 1500 м", 1500),
    MOUNTAINS("Рельеф: горы, до 3000 м", 3000),
}

object MapLayers {
    /**
     * Sentinel-2 cloudless by EOX: free for non-commercial use with attribution (CC BY-NC-SA 4.0).
     * 10 m per pixel, so there is nothing new to see past zoom 14.
     */
    val satellite: ITileSource = object : OnlineTileSourceBase(
        "S2Cloudless2020", 0, 14, 256, ".jpg",
        arrayOf("https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2020_3857/default/g/"),
        "Sentinel-2 cloudless – https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2020)",
    ) {
        override fun getTileURLString(i: Long) =
            baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getY(i) + "/" + MapTileIndex.getX(i) + ".jpg"
    }

    /**
     * Terrain Tiles from the AWS Open Data registry (Mapzen "terrarium" PNG):
     * height in metres = R·256 + G + B/256 − 32768. Open data, may be stored offline.
     */
    val terrain: ITileSource = object : OnlineTileSourceBase(
        "Terrarium", 0, 13, 256, ".png",
        arrayOf("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/"),
        "Terrain: Mapzen / AWS Terrain Tiles (SRTM, EU-DEM and others)",
    ) {
        override fun getTileURLString(i: Long) =
            baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getX(i) + "/" + MapTileIndex.getY(i) + ".png"
    }

    fun base(b: MapBase): ITileSource = if (b == MapBase.SAT) satellite else TileSourceFactory.MAPNIK

    /**
     * Switches the base map. The offline map needs its own tile provider (it draws tiles itself),
     * the online ones share the standard downloading provider. Returns an error text, or null.
     */
    fun apply(map: org.osmdroid.views.MapView, b: MapBase, ctx: Context): String? {
        val kind = b.kind
        if (kind != null) {
            val files = OfflineMaps.files(ctx, kind)
            if (files.isEmpty()) return if (kind == MapKind.HIKING) "Походной карты ещё нет: скачай её в «Ещё» → «Карты без интернета»"
                else "Офлайн-карты ещё нет: скачай её в «Ещё» → «Карты без интернета»"
            return try {
                val sharp = kind == MapKind.HIKING
                org.mapsforge.map.model.DisplayModel.setDeviceScaleFactor(if (sharp) 2f else 1f)
                val name = cacheName(kind, files)
                val src = if (sharp) SharpTileSource(name, files, theme(ctx, kind))
                    else org.osmdroid.mapsforge.MapsForgeTileSource.createFromFiles(files.toTypedArray(), theme(ctx, kind), name)
                // Labels a little larger than the lines, to stay readable on the move
                src.setUserScaleFactor(1.25f)
                map.setTileProvider(org.osmdroid.mapsforge.MapsForgeTileProvider(
                    org.osmdroid.tileprovider.util.SimpleRegisterReceiver(ctx.applicationContext), src, null))
                null
            } catch (e: Exception) {
                "Не удалось открыть офлайн-карту: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        if (map.tileProvider is org.osmdroid.mapsforge.MapsForgeTileProvider) {
            map.setTileProvider(MapTileProviderBasic(ctx.applicationContext, base(b)))
        } else map.setTileSource(base(b))
        return null
    }

    /** Drawn tiles are cached under this name, so a new or updated file does not show old tiles. */
    private fun cacheName(kind: MapKind, files: List<java.io.File>) =
        "$kind-" + Integer.toHexString(files.map { it.name + it.length() + it.lastModified() }.hashCode())

    private fun theme(ctx: Context, kind: MapKind): org.mapsforge.map.rendertheme.XmlRenderTheme {
        val file = if (kind == MapKind.HIKING) OfflineMaps.theme(ctx) else null
        if (file == null) return org.mapsforge.map.rendertheme.InternalRenderTheme.OSMARENDER
        return org.mapsforge.map.rendertheme.ExternalRenderTheme(file) { menu -> hikingStyle(menu) }
    }

    /** The «Hiking» variant of Elevate with its usual overlays, plus cycle routes, waymarks of the trails and shops. */
    private fun hikingStyle(menu: org.mapsforge.map.rendertheme.XmlRenderThemeStyleMenu): Set<String> {
        val style = menu.getLayer("elv-hiking") ?: menu.getLayer(menu.defaultValue) ?: return emptySet()
        val out = LinkedHashSet(style.categories)
        style.overlays.filter { it.isEnabled }.forEach { out += it.categories }
        for (id in listOf("elv-c_routes", "elv-waymarks", "elv-shops-h")) menu.getLayer(id)?.let { out += it.categories }
        return out
    }

    /**
     * A see-through overlay that turns terrarium tiles into a height tint, green → orange → red.
     * The colour matrix is linear, so the decoding and the colour ramp are done by the GPU for free.
     */
    fun reliefOverlay(ctx: Context, relief: Relief): TilesOverlay? {
        if (relief == Relief.OFF) return null
        val h = relief.top.toFloat()
        // t = height / top = (256·R + G − 32768) / top; channel = base + slope·t, clamped to 0..255 by Android
        fun row(base: Float, slope: Float) = floatArrayOf(slope * 256f / h, slope / h, 0f, 0f, base - slope * 32768f / h)
        val m = row(60f, 400f) + row(190f, -130f) + row(70f, -40f) + floatArrayOf(0f, 0f, 0f, 0f, 135f)
        return TilesOverlay(MapTileProviderBasic(ctx.applicationContext, terrain), ctx).apply {
            loadingBackgroundColor = Color.TRANSPARENT
            loadingLineColor = Color.TRANSPARENT
            setColorFilter(ColorMatrixColorFilter(m))
        }
    }
}
