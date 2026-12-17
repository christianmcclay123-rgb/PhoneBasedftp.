package com.webftp

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** One server session. Not thread-safe: the ViewModel serialises calls. */
interface RemoteClient : Closeable {
    /** SFTP only: "type fingerprint" of the server's host key after connect(). */
    val hostKeyFingerprint: String?
    fun connect()
    fun home(): String
    fun list(path: String): List<RemoteFile>
    fun download(path: String, out: OutputStream)
    fun upload(input: InputStream, path: String)
    fun delete(file: RemoteFile)
    fun mkdir(path: String)
    fun rename(from: String, to: String)
}

class SftpRemote(private val c: Connection) : RemoteClient {
    private var session: Session? = null
    private var chan: ChannelSftp? = null

    override var hostKeyFingerprint: String? = null
        private set

    private fun ch(): ChannelSftp = chan ?: throw IOException("Not connected")

    override fun connect() {
        val jsch = JSch()
        val useKey = c.privateKey.isNotBlank()
        if (useKey) {
            // The password field doubles as the key passphrase when a key is supplied.
            jsch.addIdentity(
                "key",
                (c.privateKey.trim() + "\n").toByteArray(),
                null,
                c.password.takeIf { it.isNotEmpty() }?.toByteArray(),
            )
        }
        val s = jsch.getSession(c.username, c.host, c.port)
        if (!useKey) s.setPassword(c.password)
        // We check the host key ourselves below (trust on first use, then pinned).
        s.setConfig("StrictHostKeyChecking", "no")
        s.timeout = 30_000
        s.connect(15_000)
        session = s

        val fp = "${s.hostKey.type} ${s.hostKey.getFingerPrint(jsch)}"
        hostKeyFingerprint = fp
        if (c.hostKey.isNotBlank() && c.hostKey != fp) {
            s.disconnect()
            throw IOException(
                "The server's identity changed (host key mismatch). " +
                    "Someone may be intercepting the connection, or the server was rebuilt. " +
                    "Edit the connection and save it to trust the new key."
            )
        }

        val channel = s.openChannel("sftp") as ChannelSftp
        channel.connect(15_000)
        chan = channel
    }

    override fun home(): String = ch().pwd()

    override fun list(path: String): List<RemoteFile> {
        val sftp = ch()
        return sftp.ls(path)
            .filterIsInstance<ChannelSftp.LsEntry>()
            .filter { it.filename != "." && it.filename != ".." }
            .map { e ->
                val full = joinPath(path, e.filename)
                val a = e.attrs
                val link = a.isLink
                val dir = a.isDir || (link && runCatching { sftp.stat(full).isDir }.getOrDefault(false))
                RemoteFile(e.filename, full, dir, a.size, a.mTime * 1000L, link)
            }
    }

    override fun download(path: String, out: OutputStream) = ch().get(path, out)

    override fun upload(input: InputStream, path: String) = ch().put(input, path, ChannelSftp.OVERWRITE)

    override fun delete(file: RemoteFile) {
        val sftp = ch()
        if (file.isDir && !file.isLink) {
            list(file.path).forEach { delete(it) }
            sftp.rmdir(file.path)
        } else {
            sftp.rm(file.path) // a symlink is removed itself, never followed
        }
    }

    override fun mkdir(path: String) = ch().mkdir(path)

    override fun rename(from: String, to: String) = ch().rename(from, to)

    override fun close() {
        runCatching { chan?.disconnect() }
        runCatching { session?.disconnect() }
    }
}

class FtpRemote(private val c: Connection) : RemoteClient {
    private val ftp: FTPClient = if (c.protocol == Protocol.FTPS) FTPSClient(false) else FTPClient()

    override val hostKeyFingerprint: String? = null

    private fun fail(what: String): Nothing =
        throw IOException("$what: ${ftp.replyString.orEmpty().trim()}")

    override fun connect() {
        ftp.connectTimeout = 15_000
        ftp.controlEncoding = "UTF-8"
        ftp.connect(c.host, c.port)
        ftp.soTimeout = 30_000
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) fail("Server refused connection")
        if (!ftp.login(c.username, c.password)) fail("Login failed")
        val f = ftp
        if (f is FTPSClient) {
            f.execPBSZ(0)
            f.execPROT("P")
        }
        ftp.enterLocalPassiveMode()
        ftp.setFileType(FTP.BINARY_FILE_TYPE)
    }

    override fun home(): String = ftp.printWorkingDirectory() ?: "/"

    override fun list(path: String): List<RemoteFile> {
        val arr = ftp.listFiles(path)
        if (arr == null || (arr.isEmpty() && !FTPReply.isPositiveCompletion(ftp.replyCode))) {
            fail("Could not list $path")
        }
        return arr
            .filter { it != null && it.name != "." && it.name != ".." }
            .map {
                RemoteFile(
                    name = it.name,
                    path = joinPath(path, it.name),
                    isDir = it.isDirectory || it.isSymbolicLink,
                    size = it.size,
                    modified = it.timestamp?.timeInMillis ?: 0L,
                    isLink = it.isSymbolicLink,
                )
            }
    }

    override fun download(path: String, out: OutputStream) {
        if (!ftp.retrieveFile(path, out)) fail("Download failed")
    }

    override fun upload(input: InputStream, path: String) {
        if (!ftp.storeFile(path, input)) fail("Upload failed")
    }

    override fun delete(file: RemoteFile) {
        if (file.isDir && !file.isLink) {
            list(file.path).forEach { delete(it) }
            if (!ftp.removeDirectory(file.path)) fail("Could not remove folder")
        } else {
            if (!ftp.deleteFile(file.path)) fail("Could not delete")
        }
    }

    override fun mkdir(path: String) {
        if (!ftp.makeDirectory(path)) fail("Could not create folder")
    }

    override fun rename(from: String, to: String) {
        if (!ftp.rename(from, to)) fail("Could not rename")
    }

    override fun close() {
        // No polite logout: on a dead connection it would hang. Dropping the socket is enough.
        runCatching { ftp.disconnect() }
    }
}
