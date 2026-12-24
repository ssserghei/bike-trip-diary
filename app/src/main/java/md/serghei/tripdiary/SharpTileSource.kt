package md.serghei.tripdiary

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.mapsforge.core.model.Tile
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.renderer.DirectRenderer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import org.osmdroid.mapsforge.MapsForgeTileSource
import org.osmdroid.util.MapTileIndex
import java.io.File
import java.io.FileInputStream

/**
 * Draws tiles of 512 px instead of osmdroid's fixed 256 px. They take the same place on the screen,
 * but thin contour lines and trail marks stay sharp. The parent class gets no files and draws nothing itself.
 */
class SharpTileSource(name: String, files: List<File>, xml: XmlRenderTheme) : MapsForgeTileSource(
    name, MIN_ZOOM, MAX_ZOOM, SIZE, emptyArray<FileInputStream>(), xml, MultiMapDataStore.DataPolicy.RETURN_ALL, null, null,
) {
    private val display = DisplayModel().apply { setFixedTileSize(SIZE) }
    private val store = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL).apply {
        files.forEach { addMapDataStore(MapFile(it), false, false) }
    }
    private val style = RenderThemeFuture(AndroidGraphicFactory.INSTANCE, xml, display).also { Thread(it).start() }
    private val drawer = DirectRenderer(store, AndroidGraphicFactory.INSTANCE, true, null)

    // One tile at a time: the map file can't be read by several threads at once
    @Synchronized
    override fun renderTile(pMapTileIndex: Long): Drawable? = try {
        val tile = Tile(MapTileIndex.getX(pMapTileIndex), MapTileIndex.getY(pMapTileIndex), MapTileIndex.getZoom(pMapTileIndex).toByte(), SIZE)
        val bmp = drawer.executeJob(RendererJob(tile, store, style, display, 1f, false, false))
        @Suppress("DEPRECATION")
        bmp?.let { BitmapDrawable(AndroidGraphicFactory.getBitmap(it)) }
    } catch (e: Exception) {
        android.util.Log.w("Rucksaga", "tile not drawn", e)
        null
    }

    override fun addTileRefresher(r: DirectRenderer.TileRefresher?) { if (r != null) drawer.addTileRefresher(r) }
    override fun setUserScaleFactor(scaleFactor: Float) = display.setUserScaleFactor(scaleFactor)

    companion object { private const val SIZE = 512 }
}
