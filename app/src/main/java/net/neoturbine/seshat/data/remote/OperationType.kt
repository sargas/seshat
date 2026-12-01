package net.neoturbine.seshat.data.remote

enum class OperationType(
    val value: String,
) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}
