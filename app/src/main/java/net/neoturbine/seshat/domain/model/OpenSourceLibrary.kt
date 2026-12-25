package net.neoturbine.seshat.domain.model

data class OpenSourceLibrary(
    val id: String,
    val name: String,
    val version: String?,
    val authors: List<String>,
    val description: String?,
    val website: String?,
    val licenses: List<OpenSourceLicense>,
)

data class OpenSourceLicense(
    val id: String,
    val name: String,
    val url: String?,
    val content: String?,
)
