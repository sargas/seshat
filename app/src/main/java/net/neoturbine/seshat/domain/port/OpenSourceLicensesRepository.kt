package net.neoturbine.seshat.domain.port

import net.neoturbine.seshat.domain.model.OpenSourceLibrary

interface OpenSourceLicensesRepository {
    suspend fun loadLibraries(): List<OpenSourceLibrary>
}
