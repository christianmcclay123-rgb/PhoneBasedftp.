@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.webftp

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

// ---------------------------------------------------------------------------
// Root
// ---------------------------------------------------------------------------

@Composable
fun App(vm: MainViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }
    Box(Modifier.fillMaxSize()) {
        when {
            vm.editor != null -> EditorScreen(vm, snackbar)
            vm.formTarget != null -> ConnectionForm(vm)
            vm.active != null -> BrowserScreen(vm, snackbar)
            else -> ConnectionsScreen(vm, snackbar)
        }
        if (vm.busy) {
            LinearProgressIndicator(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .align(Alignment.TopCenter)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Saved connections
// ---------------------------------------------------------------------------

@Composable
fun ConnectionsScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    var menuFor by remember { mutableStateOf<Connection?>(null) }
    var confirmDelete by remember { mutableStateOf<Connection?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Web FTP") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { vm.formTarget = Connection() }) {
                Icon(Icons.Default.Add, contentDescription = "Add connection")
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (vm.connections.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Tap + to add your website's server.",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp),
                )
            }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                items(vm.connections, key = { it.id }) { c ->
                    ListItem(
                        headlineContent = { Text(c.name.ifBlank { c.host }) },
                        supportingContent = { Text("${c.protocol.label} · ${c.username}@${c.host}:${c.port}") },
                        trailingContent = {
                            IconButton(onClick = { menuFor = c }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Options")
                            }
                        },
                        modifier = Modifier.clickable(enabled = !vm.busy) { vm.connect(c) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    menuFor?.let { c ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(c.name.ifBlank { c.host }) },
            text = {
                Column {
                    TextButton(onClick = { vm.formTarget = c; menuFor = null }) { Text("Edit") }
                    TextButton(onClick = { confirmDelete = c; menuFor = null }) { Text("Delete") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { menuFor = null }) { Text("Close") } },
        )
    }
    confirmDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete connection?") },
            text = { Text("\"${c.name.ifBlank { c.host }}\" and its saved password will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteConnection(c); confirmDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ConnectionForm(vm: MainViewModel) {
    val orig = vm.formTarget ?: return
    var name by remember { mutableStateOf(orig.name) }
    var protocol by remember { mutableStateOf(orig.protocol) }
    var host by remember { mutableStateOf(orig.host) }
    var port by remember { mutableStateOf(orig.port.toString()) }
    var user by remember { mutableStateOf(orig.username) }
    var pass by remember { mutableStateOf(orig.password) }
    var key by remember { mutableStateOf(orig.privateKey) }
    var dir by remember { mutableStateOf(orig.startDir) }
    var showPass by remember { mutableStateOf(false) }
    val ctx = LocalContext.current

    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { key = it.readBytes().toString(Charsets.UTF_8) }
            }
        }
    }
    BackHandler { vm.formTarget = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (orig.host.isBlank()) "New connection" else "Edit connection") },
                navigationIcon = {
                    IconButton(onClick = { vm.formTarget = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text("Name (e.g. My website)") }, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Protocol.entries.forEach { p ->
                    FilterChip(
                        selected = protocol == p,
                        onClick = { protocol = p; port = p.defaultPort.toString() },
                        label = { Text(p.label) },
                    )
                }
            }
            if (protocol == Protocol.FTP) {
                Text(
                    "Plain FTP sends your password without encryption. Use SFTP or FTPS if your host offers it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            OutlinedTextField(
                value = host, onValueChange = { host = it }, singleLine = true,
                label = { Text("Host (e.g. example.com)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = port, onValueChange = { port = it.filter(Char::isDigit) }, singleLine = true,
                label = { Text("Port") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = user, onValueChange = { user = it }, singleLine = true,
                label = { Text("Username") }, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = pass, onValueChange = { pass = it }, singleLine = true,
                label = { Text(if (key.isNotBlank()) "Key passphrase (if any)" else "Password") },
                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { TextButton(onClick = { showPass = !showPass }) { Text(if (showPass) "Hide" else "Show") } },
                modifier = Modifier.fillMaxWidth(),
            )
            if (protocol == Protocol.SFTP) {
                OutlinedTextField(
                    value = key, onValueChange = { key = it },
                    label = { Text("Private key (optional)") },
                    minLines = 3, maxLines = 5,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { keyPicker.launch(arrayOf("*/*")) }) { Text("Import key file") }
            }
            OutlinedTextField(
                value = dir, onValueChange = { dir = it }, singleLine = true,
                label = { Text("Start folder (optional, e.g. /public_html)") },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = host.isNotBlank() && user.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val h = host.trim()
                    val p = port.toIntOrNull() ?: protocol.defaultPort
                    val serverChanged = h != orig.host || p != orig.port || protocol != orig.protocol
                    vm.saveConnection(
                        orig.copy(
                            name = name.trim(),
                            protocol = protocol,
                            host = h,
                            port = p,
                            username = user.trim(),
                            password = pass,
                            privateKey = if (protocol == Protocol.SFTP) key else "",
                            startDir = dir.trim(),
                            hostKey = if (serverChanged || orig.hostKey.isBlank()) "" else orig.hostKey,
                        )
                    )
                    vm.formTarget = null
                },
            ) { Text("Save") }
        }
    }
}

// ---------------------------------------------------------------------------
// File browser
// ---------------------------------------------------------------------------

@Composable
fun BrowserScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    var menuOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<RemoteFile?>(null) }
    var renaming by remember { mutableStateOf<RemoteFile?>(null) }
    var deleting by remember { mutableStateOf<RemoteFile?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<RemoteFile?>(null) }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.upload(uris)
    }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pendingDownload
        if (uri != null && f != null) vm.download(f, uri)
        pendingDownload = null
    }

    val atRoot = vm.path == "/"
    BackHandler { if (atRoot) vm.disconnect() else vm.up() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(vm.active?.let { it.name.ifBlank { it.host } } ?: "", maxLines = 1)
                        Text(
                            vm.path,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (atRoot) vm.disconnect() else vm.up() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up one folder")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }, enabled = !vm.busy) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Upload files") }, onClick = {
                                menuOpen = false
                                uploadPicker.launch(arrayOf("*/*"))
                            })
                            DropdownMenuItem(text = { Text("New folder") }, onClick = {
                                menuOpen = false
                                newFolder = true
                            })
                            DropdownMenuItem(text = { Text("Disconnect") }, onClick = {
                                menuOpen = false
                                vm.disconnect()
                            })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            if (vm.files.isEmpty() && !vm.busy) {
                item { Text("Empty folder", Modifier.padding(24.dp)) }
            }
            items(vm.files, key = { it.path }) { f ->
                ListItem(
                    leadingContent = { Text(if (f.isDir) "📁" else "📄", style = MaterialTheme.typography.titleLarge) },
                    headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            if (f.isDir) fmtDate(f.modified)
                            else listOf(fmtSize(f.size), fmtDate(f.modified)).filter { it.isNotEmpty() }.joinToString(" · ")
                        )
                    },
                    modifier = Modifier.combinedClickable(
                        enabled = !vm.busy,
                        onClick = { if (f.isDir) vm.open(f.path) else selected = f },
                        onLongClick = { selected = f },
                    ),
                )
            }
        }
    }

    if (vm.connectionLost) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Connection lost") },
            text = { Text("The server stopped responding. You can try to reconnect, or disconnect and go back to your connections.") },
            confirmButton = { TextButton(enabled = !vm.busy, onClick = { vm.reconnect() }) { Text("Reconnect") } },
            dismissButton = { TextButton(onClick = { vm.disconnect() }) { Text("Disconnect") } },
        )
    }

    selected?.let { f ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    if (!f.isDir) {
                        TextButton(onClick = { selected = null; vm.openEditor(f) }) { Text("Edit as text") }
                        TextButton(onClick = {
                            selected = null
                            pendingDownload = f
                            savePicker.launch(f.name)
                        }) { Text("Download to phone") }
                    }
                    TextButton(onClick = { selected = null; renaming = f }) { Text("Rename") }
                    TextButton(onClick = { selected = null; deleting = f }) { Text("Delete") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Close") } },
        )
    }
    renaming?.let { f ->
        NameDialog("Rename", f.name, "Rename", onDismiss = { renaming = null }) {
            renaming = null
            if (it != f.name) vm.rename(f, it)
        }
    }
    if (newFolder) {
        NameDialog("New folder", "", "Create", onDismiss = { newFolder = false }) {
            newFolder = false
            vm.mkdir(it)
        }
    }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${f.name}?") },
            text = {
                Text(
                    if (f.isDir && !f.isLink) "This folder and everything inside it will be deleted from the server. This cannot be undone."
                    else "This will be deleted from the server. This cannot be undone."
                )
            },
            confirmButton = { TextButton(onClick = { deleting = null; vm.delete(f) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onOk: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() && '/' !in text,
                onClick = { onOk(text.trim()) },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------------------
// Text editor
// ---------------------------------------------------------------------------

@Composable
fun EditorScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    val e = vm.editor ?: return
    var text by remember(e.file.path) { mutableStateOf(e.original) }
    var confirmExit by remember { mutableStateOf(false) }
    val dirty = text != e.original
    val close: () -> Unit = {
        if (dirty) {
            confirmExit = true
        } else {
            vm.editor = null
        }
    }
    BackHandler(onBack = close)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(e.file.name + if (dirty) " •" else "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close")
                    }
                },
                actions = {
                    TextButton(enabled = dirty && !vm.busy, onClick = { vm.saveEditor(text) }) { Text("Save") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        TextField(
            value = text,
            onValueChange = { text = it },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.padding(pad).fillMaxSize().imePadding(),
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Discard changes?") },
            text = { Text("You have unsaved edits to ${e.file.name}.") },
            confirmButton = { TextButton(onClick = { confirmExit = false; vm.editor = null }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Keep editing") } },
        )
    }
}

// ---------------------------------------------------------------------------

private fun fmtSize(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.1f KB".format(b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / (1024.0 * 1024))
    else -> "%.1f GB".format(b / (1024.0 * 1024 * 1024))
}

private fun fmtDate(ms: Long): String =
    if (ms <= 0) "" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
