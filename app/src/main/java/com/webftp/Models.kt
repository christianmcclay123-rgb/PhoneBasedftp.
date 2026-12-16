package com.webftp

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.util.UUID

enum class Protocol(val label: String, val defaultPort: Int) {
    SFTP("SFTP", 22),
    FTP("FTP", 21),
    FTPS("FTPS", 21),
}

data class Connection(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val protocol: Protocol = Protocol.SFTP,
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    val password: String = "",
    val privateKey: String = "",
    val startDir: String = "",
    /** SFTP server key fingerprint, saved on first connect and checked every time after. */
    val hostKey: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("protocol", protocol.name)
        .put("host", host)
        .put("port", port)
        .put("username", username)
        .put("password", password)
        .put("privateKey", privateKey)
        .put("startDir", startDir)
        .put("hostKey", hostKey)

    companion object {
        fun fromJson(o: JSONObject): Connection {
            val proto = runCatching { Protocol.valueOf(o.optString("protocol", "SFTP")) }
                .getOrDefault(Protocol.SFTP)
            return Connection(
                id = o.optString("id", UUID.randomUUID().toString()),
                name = o.optString("name"),
                protocol = proto,
                host = o.optString("host"),
                port = o.optInt("port", proto.defaultPort),
                username = o.optString("username"),
                password = o.optString("password"),
                privateKey = o.optString("privateKey"),
                startDir = o.optString("startDir"),
                hostKey = o.optString("hostKey"),
            )
        }
    }
}

data class RemoteFile(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long, // epoch millis, 0 if unknown
    val isLink: Boolean = false,
)

fun joinPath(parent: String, name: String): String =
    if (parent.endsWith("/")) parent + name else "$parent/$name"

fun parentOf(path: String): String {
    val t = path.trimEnd('/')
    if (t.isEmpty()) return "/"
    return t.substringBeforeLast('/', "").ifEmpty { "/" }
}

fun displayName(cr: ContentResolver, uri: Uri): String {
    runCatching {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getString(0)
                if (!n.isNullOrBlank()) return n.replace('/', '_')
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "upload"
}
