package com.fpf.smartscan.ui.components.media

import android.content.ClipData
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.fpf.smartscan.ui.R
import com.fpf.smartscan.core.collections.CollectionType
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaStoreHelper
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun MediaDetailsCard(
    item: MediaItem,
    collections: List<Triple<Long, String, CollectionType>>,
    modifier: Modifier = Modifier,
    scrollState: ScrollState,
    onCollectionClick: ((Long, CollectionType) -> Unit)? = null,
    onEditDescription: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val viewCollectionEnabled = onCollectionClick != null
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val textColor = if (item.description.isNullOrBlank()) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val path = remember(item.uri) {
        MediaStoreHelper.getReadablePath(context, item.uri)
    }
    val dateAdded = remember(item.dateAdded) {
        DateFormat.getDateTimeInstance().format(Date(item.dateAdded * 1000L))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.systemBars.only(WindowInsetsSides.Bottom)
            )
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .verticalScroll(scrollState)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.description),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.weight(1f))

            onEditDescription?.let {
                TextButton(onClick = it) {
                    Text(if (item.description.isNullOrBlank()) stringResource(R.string.add_description) else stringResource(R.string.edit))
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(bottom = 12.dp))

        Text(
            text = item.description?.takeIf { it.isNotBlank() } ?: stringResource(R.string.placeholders_media_detail_description),
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            modifier = Modifier.pointerInput(item.description) {
                detectTapGestures (
                    onLongPress = {
                        item.description?.takeIf { it.isNotBlank() }?.let {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Description", AnnotatedString(it))))
                            }
                        }
                    }
                )
            }
        )

        if (collections.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                collections.forEach { (id, name, type) ->
                    AssistChip(
                        onClick = {
                            if (viewCollectionEnabled) {
                                onCollectionClick(id, type)
                            }
                        },
                        label = { Text("#$name") },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = when (type) {
                                CollectionType.CLUSTER -> MaterialTheme.colorScheme.primaryContainer
                                CollectionType.TAG -> MaterialTheme.colorScheme.secondaryContainer
                            }
                        ),
                        shape = MaterialTheme.shapes.extraLarge,
                        border = AssistChipDefaults.assistChipBorder(
                            enabled = true,
                            borderColor = when (type) {
                                CollectionType.CLUSTER -> MaterialTheme.colorScheme.primary
                                CollectionType.TAG -> MaterialTheme.colorScheme.secondary
                            }
                        )
                    )
                }
            }
        }
        Column(
            modifier = Modifier.padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val color = MaterialTheme.colorScheme.onSurface.copy(0.7f)
            path?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color=color
                )
            }

            Text(
                text = dateAdded,
                style = MaterialTheme.typography.bodyMedium,
                color = color
            )
        }
    }
}