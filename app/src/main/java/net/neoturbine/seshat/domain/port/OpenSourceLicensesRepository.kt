package net.neoturbine.seshat.domain.port

import net.neoturbine.seshat.domain.model.OpenSourceLibrary

fun interface OpenSourceLicensesRepository {
    suspend fun loadLibraries(): List<OpenSourceLibrary>

    companion object {
        val Empty: OpenSourceLicensesRepository = OpenSourceLicensesRepository { emptyList() }
    }
}
