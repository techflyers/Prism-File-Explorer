package com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.ui

import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.techflyers.compose.file.explorer.coil.remote.RemoteFileFetcher
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.buildThumbnailImageRequest
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.RemoteFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote.*
import com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.RemoteExplorerTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteExplorerScreen(tab: RemoteExplorerTab) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conn = tab.connection

    var currentPath by remember { mutableStateOf(conn.rootPath.ifEmpty { "/" }) }
    var fileItems by remember { mutableStateOf<List<RemoteFileItem>>(emptyList()) }
    var isConnected by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var progressText by remember { mutableStateOf("") }
    var reloadTrigger by remember { mutableStateOf(0) }

    var showCreateDirDialog by remember { mutableStateOf(false) }
    var showLocalFilePicker by remember { mutableStateOf(false) }
    var newDirName by remember { mutableStateOf("") }

    // Use pooled client for connection reuse & auto-reconnection
    val client = remember(conn.id) {
        RemoteConnectionPool.clientFor(conn)
    }

    // Connect & Load listing
    LaunchedEffect(currentPath, reloadTrigger) {
        isLoading = true
        errorMessage = null
        try {
            if (!isConnected) {
                withContext(Dispatchers.IO) {
                    client.connect()
                }
                isConnected = true
            }
            val items = withContext(Dispatchers.IO) {
                client.listDirectory(currentPath)
            }
            fileItems = items
            isLoading = false
            errorMessage = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            isLoading = false
            errorMessage = e.message ?: "Failed to load directory"
        }
    }

    Scaffold(
        floatingActionButton = {
            if (isConnected && errorMessage == null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    FloatingActionButton(
                        onClick = { showCreateDirDialog = true },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Create Directory")
                    }
                    FloatingActionButton(
                        onClick = { showLocalFilePicker = true }
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = "Upload File")
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Header navigation bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val parent = RemotePaths.parent(currentPath)
                val canGoBack = parent != null && !RemotePaths.isRootOf(currentPath, conn.rootPath) && currentPath != "/"
                if (canGoBack) {
                    IconButton(onClick = {
                        currentPath = parent ?: "/"
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = conn.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = currentPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        com.techflyers.compose.file.explorer.App.Companion.globalClass.mainActivityManager.openToolInNewTab(
                            com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.NetworkConnectionWizardTab(
                                editingConnection = conn
                            )
                        )
                    }
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit Connection Settings")
                }
                IconButton(onClick = { reloadTrigger++ }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                }
            }

            HorizontalDivider()

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (errorMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = errorMessage ?: "Connection error",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { reloadTrigger++ }) {
                                Text("Retry")
                            }
                            OutlinedButton(
                                onClick = {
                                    com.techflyers.compose.file.explorer.App.Companion.globalClass.mainActivityManager.openToolInNewTab(
                                        com.techflyers.compose.file.explorer.screen.main.tab.nfile_tools.NetworkConnectionWizardTab(
                                            editingConnection = conn
                                        )
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit Settings")
                            }
                        }
                    }
                }
            } else if (fileItems.isEmpty() && isConnected) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.CloudQueue,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            modifier = Modifier.size(72.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No files found",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(fileItems) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (item.isDirectory) {
                                        currentPath = item.path
                                    } else {
                                        // Download to cache and open
                                        isBusy = true
                                        progressText = "Downloading file..."
                                        scope.launch {
                                            try {
                                                val safeName = File(item.name).name.ifBlank { "file" }
                                                val localCacheFile = File(context.cacheDir, "remote_$safeName")
                                                withContext(Dispatchers.IO) {
                                                    client.downloadFile(item.path, localCacheFile.absolutePath) {}
                                                }
                                                withContext(Dispatchers.Main) {
                                                    isBusy = false
                                                    val localHolder = LocalFileHolder(localCacheFile)
                                                    localHolder.open(context, false, false, null)
                                                }
                                            } catch (e: Exception) {
                                                e.printStackTrace()
                                                withContext(Dispatchers.Main) {
                                                    isBusy = false
                                                    Toast.makeText(context, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    }
                                }
                                .padding(vertical = 12.dp, horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val remoteHolder = remember(conn, item.path, item.size, item.modified) {
                                RemoteFileHolder(connection = conn, remotePath = item.path, item = item)
                            }
                            var useCoil by remember(remoteHolder.uniquePath, remoteHolder.size, conn.effectiveShowThumbnails) {
                                mutableStateOf(!item.isDirectory && RemoteFileFetcher.supports(remoteHolder))
                            }
                            if (useCoil) {
                                AsyncImage(
                                    model = buildThumbnailImageRequest(context, remoteHolder, 192),
                                    contentDescription = null,
                                    filterQuality = FilterQuality.Low,
                                    contentScale = ContentScale.Crop,
                                    onError = { useCoil = false },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            } else {
                                Icon(
                                    imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                    contentDescription = null,
                                    tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!item.isDirectory) {
                                    Text(
                                        text = item.formattedSize,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Download action
                            if (!item.isDirectory) {
                                IconButton(onClick = {
                                    isBusy = true
                                    progressText = "Saving to Downloads..."
                                    scope.launch {
                                        try {
                                            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                            val destFile = File(downloadsDir, item.name)
                                            withContext(Dispatchers.IO) {
                                                client.downloadFile(item.path, destFile.absolutePath) {}
                                            }
                                            withContext(Dispatchers.Main) {
                                                isBusy = false
                                                Toast.makeText(context, "Saved to Downloads: ${item.name}", Toast.LENGTH_SHORT).show()
                                            }
                                        } catch (e: Exception) {
                                            withContext(Dispatchers.Main) {
                                                isBusy = false
                                                Toast.makeText(context, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                }) {
                                    Icon(Icons.Rounded.Download, contentDescription = "Download")
                                }
                            }

                            // Delete action
                            IconButton(onClick = {
                                isBusy = true
                                progressText = "Deleting remote item..."
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            client.delete(item.path, item.isDirectory)
                                        }
                                        val items = withContext(Dispatchers.IO) {
                                            client.listDirectory(currentPath)
                                        }
                                        withContext(Dispatchers.Main) {
                                            fileItems = items
                                            isBusy = false
                                            Toast.makeText(context, "Deleted remote item", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        withContext(Dispatchers.Main) {
                                            isBusy = false
                                            Toast.makeText(context, "Delete failed: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    }
                }
            }
        }

        if (isBusy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier.padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(text = progressText, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showCreateDirDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDirDialog = false },
            title = { Text("Create Directory") },
            text = {
                OutlinedTextField(
                    value = newDirName,
                    onValueChange = { newDirName = it },
                    label = { Text("Directory Name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newDirName.trim()
                        if (name.isNotEmpty()) {
                            showCreateDirDialog = false
                            isBusy = true
                            progressText = "Creating directory..."
                            scope.launch {
                                try {
                                    val fullPath = RemotePaths.join(currentPath, name)
                                    withContext(Dispatchers.IO) {
                                        client.createDirectory(fullPath)
                                    }
                                    val items = withContext(Dispatchers.IO) {
                                        client.listDirectory(currentPath)
                                    }
                                    withContext(Dispatchers.Main) {
                                        fileItems = items
                                        isBusy = false
                                        newDirName = ""
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        isBusy = false
                                        Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    },
                    enabled = newDirName.isNotEmpty()
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDirDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    FileSelectionDialog(
        show = showLocalFilePicker,
        onDismissRequest = { showLocalFilePicker = false },
        onItemsSelected = { selected ->
            if (selected.isNotEmpty()) {
                isBusy = true
                progressText = "Uploading ${selected.size} files..."
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            for (file in selected) {
                                val remoteFile = RemotePaths.join(currentPath, file.name)
                                client.uploadFile(file.absolutePath, remoteFile) {}
                            }
                        }
                        val items = withContext(Dispatchers.IO) {
                            client.listDirectory(currentPath)
                        }
                        withContext(Dispatchers.Main) {
                            fileItems = items
                            isBusy = false
                            Toast.makeText(context, "Uploaded successfully", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            isBusy = false
                            Toast.makeText(context, "Upload failed: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    )
}
