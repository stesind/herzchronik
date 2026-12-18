package de.herzchronik.data

import android.content.Context
import de.herzchronik.ble.FoundDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bekannte Blutdruckgeräte, mit denen sich die App automatisch verbindet und synchronisiert,
 * und abgelehnte Geräte, nach denen nicht erneut gefragt wird. Gespeichert in SharedPreferences.
 */
class KnownDevices(context: Context) {

    private val prefs = context.getSharedPreferences("herzchronik_devices", Context.MODE_PRIVATE)

    private val _known = MutableStateFlow(readKnown())
    val known: StateFlow<List<FoundDevice>> = _known.asStateFlow()

    init {
        migrateLegacy(context)
    }

    fun isKnown(address: String): Boolean = _known.value.any { it.address == address }

    fun isIgnored(address: String): Boolean = ignoredSet().contains(address)

    /** Fügt ein Gerät hinzu (oder aktualisiert dessen Namen) und hebt eine frühere Ablehnung auf. */
    fun add(address: String, name: String?) {
        val updated = _known.value.filterNot { it.address == address } + FoundDevice(name, address, bonded = false)
        saveKnown(updated)
        if (isIgnored(address)) saveIgnored(ignoredSet() - address)
    }

    fun remove(address: String) {
        saveKnown(_known.value.filterNot { it.address == address })
    }

    /** Merkt sich "Ignorieren": für dieses Gerät wird nicht mehr gefragt. */
    fun ignore(address: String) {
        saveIgnored(ignoredSet() + address)
    }

    // ---------- Speicherung ----------

    private fun readKnown(): List<FoundDevice> =
        (prefs.getStringSet(KEY_KNOWN, emptySet()) ?: emptySet())
            .mapNotNull { entry ->
                val parts = entry.split(SEP, limit = 2)
                parts.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { addr ->
                    FoundDevice(parts.getOrNull(1)?.takeIf { it.isNotBlank() }, addr)
                }
            }
            .sortedBy { it.address }

    private fun saveKnown(list: List<FoundDevice>) {
        prefs.edit().putStringSet(KEY_KNOWN, list.map { "${it.address}$SEP${it.name.orEmpty()}" }.toSet()).apply()
        _known.value = list.sortedBy { it.address }
    }

    private fun ignoredSet(): Set<String> = prefs.getStringSet(KEY_IGNORED, emptySet()) ?: emptySet()

    private fun saveIgnored(set: Set<String>) {
        prefs.edit().putStringSet(KEY_IGNORED, set.toSet()).apply()
    }

    /** Übernimmt das einzelne Gerät aus früheren Versionen der App. */
    private fun migrateLegacy(context: Context) {
        val old = context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
        val address = old.getString("device_address", null) ?: return
        if (!isKnown(address)) add(address, old.getString("device_name", null))
        old.edit().remove("device_address").remove("device_name").apply()
    }

    private companion object {
        const val KEY_KNOWN = "known"
        const val KEY_IGNORED = "ignored"
        const val SEP = "\t"
    }
}
