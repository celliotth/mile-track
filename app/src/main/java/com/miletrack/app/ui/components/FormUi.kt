package com.miletrack.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.theme.color

/** Corner shape of every text field that sits on a page. */
val FIELD_SHAPE = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)

/**
 * A form field with its label above it, so the label stays readable while the field is empty.
 * [field] gets a modifier that tells screen readers the label; put it on the text field.
 */
@Composable
fun LabeledField(label: String, modifier: Modifier = Modifier, field: @Composable (Modifier) -> Unit) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        field(Modifier.semantics { contentDescription = label })
    }
}

/** Where this page sits ("Trips"), and one tap back to it. */
@Composable
fun BackCrumb(parent: String, onBack: () -> Unit) {
    Text(
        "‹ $parent",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clickable(onClickLabel = "Back to $parent", role = Role.Button, onClick = onBack)
            .heightIn(min = 48.dp)
            .wrapContentHeight()
            .padding(end = 16.dp),
    )
}

data class MenuAction(
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    /** Shown last, in red, below a line that keeps it away from the other choices. */
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** A three-dot button that opens a short list of less-used actions. */
@Composable
fun OverflowMenu(description: String, actions: List<MenuAction>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.sortedBy { it.destructive }.forEachIndexed { i, action ->
                if (action.destructive && i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                val error = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = action.icon?.let { { Icon(it, contentDescription = null) } },
                    enabled = action.enabled,
                    colors = if (action.destructive) {
                        MenuDefaults.itemColors(textColor = error, leadingIconColor = error)
                    } else {
                        MenuDefaults.itemColors()
                    },
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/**
 * Category choice: a quiet outline with the category's color as a dot, filled with that color
 * once it is the picked one.
 */
@Composable
fun CategoryButton(
    category: DriveCategory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    label: String = category.label,
) {
    val color = category.color()
    val scheme = MaterialTheme.colorScheme
    val content = if (selected) textOn(color) else scheme.onSurface
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp).semantics { this.selected = selected },
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        border = BorderStroke(1.dp, if (selected) color else scheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) color else Color.Transparent,
            contentColor = content,
        ),
    ) {
        if (!selected) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** The user picks the category colors, so use whichever text reads better on [color]. */
fun textOn(color: Color) = if (color.luminance() > 0.18f) Color.Black else Color.White
