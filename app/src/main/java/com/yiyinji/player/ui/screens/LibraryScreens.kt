@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yiyinji.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yiyinji.player.model.MediaAlbum
import com.yiyinji.player.model.MediaSourceType

/** 媒体库筛选来源 */
enum class LibrarySourceFilter(val label: String) {
    ALL("全部"),
    LOCAL("本地"),
    WEBDAV("WebDAV"),
}

@Composable
fun LibraryHomeScreen(
    albums: List<MediaAlbum>,
    isLoading: Boolean,
    errorMessage: String?,
    searchQuery: String,
    sourceFilter: LibrarySourceFilter,
    gridColumns: Int,
    gridState: LazyGridState,
    onSearchChange: (String) -> Unit,
    onSourceFilterChange: (LibrarySourceFilter) -> Unit,
    onAddLocalFolder: () -> Unit,
    onScanMediaStore: () -> Unit,
    onAddWebDav: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAlbum: (MediaAlbum) -> Unit,
    onOpenGuide: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val filtered = remember(albums, searchQuery, sourceFilter) {
        val kw = searchQuery.trim().lowercase()
        albums.filter { album ->
            val srcOk = when (sourceFilter) {
                LibrarySourceFilter.ALL -> true
                LibrarySourceFilter.LOCAL -> album.sourceType != MediaSourceType.WEBDAV
                LibrarySourceFilter.WEBDAV -> album.sourceType == MediaSourceType.WEBDAV
            }
            val kwOk = kw.isEmpty() ||
                album.title.lowercase().contains(kw) ||
                album.subtitle.lowercase().contains(kw)
            srcOk && kwOk
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // 顶部标题与刷新/快捷按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "媒体库",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onAddLocalFolder) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "添加本地文件夹")
            }
            IconButton(onClick = onAddWebDav) {
                Icon(Icons.Default.Cloud, contentDescription = "添加 WebDAV 远程源")
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新媒体库")
            }
            IconButton(onClick = onOpenGuide) {
                Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "使用指引")
            }
        }

        // 搜索框
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("搜索专辑、文件夹或来源…") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "清空搜索")
                    }
                }
            },
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(10.dp))

        // 来源切换 + 系统音频库扫描快捷芯片
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(LibrarySourceFilter.entries) { f ->
                FilterChip(
                    selected = sourceFilter == f,
                    onClick = { onSourceFilterChange(f) },
                    label = { Text(f.label) },
                )
            }
            item {
                AssistChip(
                    onClick = onScanMediaStore,
                    label = { Text("扫描系统音频") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.LibraryMusic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
        }

        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (filtered.isEmpty() && !isLoading) {
            LibraryEmptyGuide(
                hasAnyAlbums = albums.isNotEmpty(),
                onAddLocalFolder = onAddLocalFolder,
                onScanMediaStore = onScanMediaStore,
                onAddWebDav = onAddWebDav,
                onOpenGuide = onOpenGuide,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns.coerceIn(1, 3)),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtered, key = { it.albumId }) { album ->
                    AlbumGridCard(
                        album = album,
                        onClick = { onOpenAlbum(album) },
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun LibraryEmptyGuide(
    hasAnyAlbums: Boolean,
    onAddLocalFolder: () -> Unit,
    onScanMediaStore: () -> Unit,
    onAddWebDav: () -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        ElevatedCard(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = if (hasAnyAlbums) "没有匹配的音频专辑" else "添加你的第一个音频目录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (hasAnyAlbums) {
                        "尝试更换搜索关键词或切换顶部来源筛选。"
                    } else {
                        "译音姬是纯净的本地与标准 WebDAV 播放器。你可以选择手机里的音频文件夹、扫描系统音乐库，或挂载自己的 WebDAV 网盘/NAS。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!hasAnyAlbums) {
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onAddLocalFolder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("选择本地文件夹（SAF）")
                    }
                    OutlinedButton(
                        onClick = onScanMediaStore,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.LibraryMusic, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("扫描系统音频库")
                    }
                    OutlinedButton(
                        onClick = onAddWebDav,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Cloud, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("添加 WebDAV 远程目录")
                    }
                    TextButton(onClick = onOpenGuide) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("不知道怎么开始？查看使用指引")
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumGridCard(
    album: MediaAlbum,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.15f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (album.coverUri.isNotBlank()) {
                    AsyncImage(
                        model = album.coverUri,
                        contentDescription = album.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = if (album.sourceType == MediaSourceType.WEBDAV) Icons.Default.Cloud else Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        modifier = Modifier.size(42.dp),
                    )
                }

                // 来源角标
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                ) {
                    Text(
                        text = when (album.sourceType) {
                            MediaSourceType.LOCAL_SAF -> "本地"
                            MediaSourceType.LOCAL_MEDIASTORE -> "媒体库"
                            MediaSourceType.WEBDAV -> "WebDAV"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }

                if (album.hasSubtitle) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "字幕",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaText = buildString {
                    if (album.trackCount > 0) append("${album.trackCount} 条音轨")
                    if (album.subtitle.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(album.subtitle)
                    }
                }
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

