package com.lostnfound.app.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Backpack
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Diamond
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.lostnfound.app.data.Category
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.theme.labelColor
import com.lostnfound.app.ui.theme.onLabelColor

/** "Lost" in coral or "Found" in green: the same small label on cards, the item screen and matches. */
@Composable
fun TypeLabel(type: ItemType, modifier: Modifier = Modifier) {
    Surface(color = type.labelColor, contentColor = type.onLabelColor, shape = MaterialTheme.shapes.small, modifier = modifier) {
        Text(type.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** Stands in for a photo on items posted without one. */
val Category.icon: ImageVector
    get() = when (this) {
        Category.ELECTRONICS -> Icons.Outlined.Devices
        Category.ID_CARD -> Icons.Outlined.Badge
        Category.WALLET -> Icons.Outlined.AccountBalanceWallet
        Category.KEYS -> Icons.Outlined.Key
        Category.BAG -> Icons.Outlined.Backpack
        Category.CLOTHING -> Icons.Outlined.Checkroom
        Category.BOTTLE -> Icons.Outlined.LocalDrink
        Category.BOOKS -> Icons.AutoMirrored.Outlined.MenuBook
        Category.JEWELLERY -> Icons.Outlined.Diamond
        Category.OTHER -> Icons.Outlined.Category
    }
