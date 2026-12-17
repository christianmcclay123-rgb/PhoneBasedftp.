package com.webftp

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

data class EditorState(val file: RemoteFile, val original: String)

private const val MAX_EDIT_BYTES = 500_000

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConnectionStore(app)

    var connections by mutableStateOf(store.load())
        private set

    /** Non-null while the add/edit form is open. */
    var formTarget by mutableStateOf<Connection?>(null)

    var active by mutableStateOf<Connection?>(null)
        private set
    var path by mutableStateOf("/")
        private set
    var files by mutableStateOf<List<RemoteFile>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var editor by mutableStateOf<EditorState?>(null)

    /** True when the server connection died and a reconnect didn't work. The UI then offers Reconnect / Disconnect. */
    var connectionLost by mutableStateOf(false)
        private set

    private var userDisconnected = false
    private var client: RemoteClient? = null
    private val lock = Mutex()

    // ---- saved connections -------------------------------------------------

    fun saveConnection(c: Connection) {
        connections = if (connections.any { it.id == c.id }) {
            connections.map { if (it.id == c.id) c else it }
        } else {
            connections + c
        }
        store.save(connections)
    }

    fun deleteConnection(c: Connection) {
        connections = connections.filter { it.id != c.id }
        store.save(connections)
    }

    // ---- plumbing ----------------------------------------------------------

    private fun launchOp(block: suspend () -> Unit) {
        viewModelScope.launch {
            busy = true
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!userDisconnected) {
                    message = e.message ?: e.javaClass.simpleName
                    if (active != null && (client == null || looksDropped(e))) connectionLost = true
                }
            } finally {
                busy = false
            }
        }
    }

    /** Runs [block] on the server connection. If the connection has dropped (idle timeout), reconnects once and retries. */
    private suspend fun <T> io(block: (RemoteClient) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                block(client ?: throw IOException("Not connected"))
            } catch (e: Exception) {
                if (!looksDropped(e) || active == null) throw e
                reconnectLocked()
                block(client ?: throw IOException("Not connected"))
            }
        }
    }

    private fun looksDropped(e: Exception): Boolean {
        val m = (e.message ?: "").lowercase()
        return listOf(
            "broken pipe", "connection reset", "connection closed", "session is down",
            "socket closed", "eof", "timed out", "421", "not connected",
        ).any { it in m }
    }

    private fun reconnectLocked() {
        val c = active ?: throw IOException("Not connected")
        val old = client
        client = null
        runCatching { old?.close() }
        val r: RemoteClient = if (c.protocol == Protocol.SFTP) SftpRemote(c) else FtpRemote(c)
        try {
            r.connect()
        } catch (e: Exception) {
            runCatching { r.close() }
            throw e
        }
        client = r
    }

    // ---- session -----------------------------------------------------------

    fun connect(c: Connection) = launchOp {
        userDisconnected = false
        val rc = withContext(Dispatchers.IO) {
            val r: RemoteClient = if (c.protocol == Protocol.SFTP) SftpRemote(c) else FtpRemote(c)
            try {
                r.connect()
            } catch (e: Exception) {
                runCatching { r.close() }
                throw e
            }
            r
        }
        client = rc
        var conn = c
        val fp = rc.hostKeyFingerprint
        if (fp != null && c.hostKey.isBlank()) {
            conn = c.copy(hostKey = fp)
            saveConnection(conn)
            message = "First connection: server identity saved."
        }
        active = conn
        val start = conn.startDir.ifBlank { io { it.home() } }
        load(start)
    }

    /** Works even if an operation is stuck: closes the socket without waiting for it, which also unblocks that operation. */
    fun disconnect() {
        userDisconnected = true
        val c = client
        client = null
        active = null
        editor = null
        files = emptyList()
        connectionLost = false
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { c?.close() }
        }
    }

    fun reconnect() = launchOp {
        connectionLost = false
        withContext(Dispatchers.IO) { lock.withLock { reconnectLocked() } }
        load(path)
    }

    // ---- browsing ----------------------------------------------------------

    private suspend fun load(p: String) {
        val list = io { it.list(p) }
        files = list.sortedWith(compareByDescending<RemoteFile> { it.isDir }.thenBy { it.name.lowercase() })
        path = p
    }

    fun open(p: String) = launchOp { load(p) }
    fun refresh() = open(path)
    fun up() = open(parentOf(path))

    // ---- file operations ---------------------------------------------------

    fun upload(uris: List<Uri>) = launchOp {
        val cr = getApplication<Application>().contentResolver
        val dir = path
        for (u in uris) {
            val name = displayName(cr, u)
            io { r ->
                val input = cr.openInputStream(u) ?: throw IOException("Cannot read $name")
                input.use { r.upload(it, joinPath(dir, name)) }
            }
        }
        message = "Uploaded ${uris.size} file(s)"
        load(dir)
    }

    fun download(f: RemoteFile, uri: Uri) = launchOp {
        val cr = getApplication<Application>().contentResolver
        io { r ->
            val out = cr.openOutputStream(uri, "w") ?: throw IOException("Cannot write to that location")
            out.use { r.download(f.path, it) }
        }
        message = "Saved ${f.name}"
    }

    fun delete(f: RemoteFile) = launchOp {
        val dir = path
        io { it.delete(f) }
        load(dir)
    }

    fun rename(f: RemoteFile, newName: String) = launchOp {
        val dir = path
        io { it.rename(f.path, joinPath(dir, newName)) }
        load(dir)
    }

    fun mkdir(name: String) = launchOp {
        val dir = path
        io { it.mkdir(joinPath(dir, name)) }
        load(dir)
    }

    // ---- text editor -------------------------------------------------------

    fun openEditor(f: RemoteFile) = launchOp {
        if (f.size > MAX_EDIT_BYTES) throw IOException("File is too large to edit here (max 500 KB).")
        val bytes = io { r -> ByteArrayOutputStream().also { r.download(f.path, it) }.toByteArray() }
        if (bytes.any { it == 0.toByte() }) throw IOException("This looks like a binary file, not text.")
        editor = EditorState(f, String(bytes, Charsets.UTF_8))
    }

    fun saveEditor(text: String) = launchOp {
        val e = editor ?: return@launchOp
        io { r -> r.upload(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), e.file.path) }
        editor = e.copy(original = text)
        message = "Saved ${e.file.name}"
    }

    override fun onCleared() {
        val c = client
        client = null
        Thread { runCatching { c?.close() } }.start()
    }
}
