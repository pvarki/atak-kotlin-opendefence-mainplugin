package fi.opendefence.atak.main.config

import android.app.Activity
import android.content.Context
import com.atakmap.android.util.PdfHelper
import com.atakmap.coremap.filesystem.FileSystemUtils

/**
 * The user manual, which only TPP builds carry in their assets: ATAK's PdfHelper copies it under ATAK's tools folder and
 * opens it in the device's PDF viewer. The settings page and ODMain's menu both open it.
 */
internal object UserManual {
    private const val ASSET = "usermanual.pdf"
    private const val FILE = "tools/odmain/usermanual.pdf"

    fun inBuild(plugin: Context): Boolean = plugin.assets.list("")?.contains(ASSET) == true

    fun open(
        plugin: Context,
        host: Activity,
    ) = PdfHelper.extractAndShow(plugin, host, ASSET, FileSystemUtils.getItem(FILE).path, true)
}
