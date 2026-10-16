package fi.opendefence.atak.main.config

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * Admin config from ATAK's own preferences, where a Deploy App data package puts it (spike S0-4). Every value is
 * parsed by `:core` as untrusted input. [onChange] runs when any ODMain key changes.
 */
internal class AdminConfig(
    private val log: PluginLog,
    private val onChange: () -> Unit,
) {
    private val prefs: SharedPreferences =
        MapView.getMapView().context.let { it.getSharedPreferences("${it.packageName}_preferences", Context.MODE_PRIVATE) }

    // Held in a field: SharedPreferences keeps its listeners weakly.
    private val listener =
        object : SharedPreferences.OnSharedPreferenceChangeListener {
            override fun onSharedPreferenceChanged(
                sharedPreferences: SharedPreferences,
                key: String?,
            ) {
                if (key == null || key.startsWith(PREFIX)) onChange()
            }
        }

    fun start() = prefs.registerOnSharedPreferenceChangeListener(listener)

    fun stop() = prefs.unregisterOnSharedPreferenceChangeListener(listener)

    fun enemyPalette(): Palette = palette("${PREFIX}palette_enemy", Identity.HOSTILE, Palette.DEFAULT_ENEMY)

    fun friendlyPalette(): Palette = palette("${PREFIX}palette_friendly", Identity.FRIEND, Palette.DEFAULT_FRIENDLY)

    fun orbat(): Orbat = Orbat.parse(prefs.getString("${PREFIX}orbat", null)).also { skippedLines("orbat", it.skipped) }

    fun myUnitId(): String? = prefs.getString(MY_UNIT, null)

    fun setMyUnit(id: String?) = prefs.edit().putString(MY_UNIT, id).apply()

    private fun palette(
        key: String,
        identity: Identity,
        fallback: Palette,
    ): Palette = Palette.parse(prefs.getString(key, null), identity, fallback).also { skippedLines(key, it.skipped) }

    private fun skippedLines(
        what: String,
        count: Int,
    ) {
        if (count > 0) log.audit("skipped $count malformed admin config lines in $what")
    }

    private companion object {
        const val PREFIX = "odmain_"
        const val MY_UNIT = "${PREFIX}my_unit"
    }
}
