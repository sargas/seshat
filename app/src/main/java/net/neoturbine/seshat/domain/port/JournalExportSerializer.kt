package net.neoturbine.seshat.domain.port

import net.neoturbine.seshat.domain.model.JournalExportSnapshot

/**
 * Outbound port that serializes a [JournalExportSnapshot] into a portable JSON representation.
 */
fun interface JournalExportSerializer {
    fun encodeJson(snapshot: JournalExportSnapshot): String
}
