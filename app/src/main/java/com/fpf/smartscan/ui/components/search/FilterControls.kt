package com.fpf.smartscan.ui.components.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.fpf.smartscan.R
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.ui.action.MenuActionConfig
import com.fpf.smartscan.ui.components.common.DropDownMenuWrapper

@Composable
fun FilterControls(
    dateFilter: Long?,
    mediaTypeFilter: MediaType?,
    duplicateFilter: Boolean?,
    mediaTypeOptions: List<Pair<String, MediaType>>,
    duplicateOptions: List<Pair<String, Boolean?>>,
    dateOptions: List<Pair<String, Long?>>,
    onMediaTypeChange: (MediaType?) -> Unit,
    onDuplicateChange: (Boolean?) -> Unit,
    onDateChange: (Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterCategory(
            label = stringResource(R.string.media_type_title),
            selectedOption = mediaTypeFilter,
            options = mediaTypeOptions,
            onClick = onMediaTypeChange
        )
        FilterCategory(
            label = stringResource(R.string.duplicate_label),
            selectedOption =duplicateFilter,
            options =duplicateOptions,
            onClick = onDuplicateChange,
        )
        FilterCategory(
            label = "Date",
            selectedOption = dateFilter,
            options = dateOptions,
            onClick =onDateChange,
        )
    }
}

@Composable
private fun <T>FilterCategory(
    label: String,
    selectedOption: T?,
    options: List<Pair<String, T?>>,
    onClick: (T?) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val actions = options.map{(label, value ) ->  MenuActionConfig.Button(
        label=label,
        onClick = { onClick(value) },
        isSelected = value == selectedOption
    ) }

    val categoryLabel = options.find{it.second == selectedOption}?.first?: label

    Box{
        Row(
            modifier = modifier
                .clip(MaterialTheme.shapes.medium)
                .clickable { expanded = true }
                .padding(horizontal = 8.dp)
            ,
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text=categoryLabel,
                style= MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Icon(
                tint = MaterialTheme.colorScheme.primary,
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = "menu"
            )
        }
        DropDownMenuWrapper(
            offset = DpOffset(x = 0.dp, y = 8.dp),
            expanded = expanded,
            actions = actions,
            onClose = {expanded = false}
        )
    }
}