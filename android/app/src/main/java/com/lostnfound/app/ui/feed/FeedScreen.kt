package com.lostnfound.app.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.lostnfound.app.ui.theme.BrandIndigo
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lostnfound.app.data.Me
import com.lostnfound.app.ui.formatDate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.ui.common.EmptyState
import com.lostnfound.app.ui.common.PagedItemList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    vm: FeedViewModel,
    onOpenItem: (String) -> Unit,
    onReport: () -> Unit,
    onMyItems: () -> Unit,
    onMyClaims: () -> Unit,
    unread: Int,
    onNotifications: () -> Unit,
    onStaff: () -> Unit,
    onSignOut: () -> Unit,
) {
    val list by vm.list.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val me by vm.me.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.loadMe()
        onPauseOrDispose { }
    }
    val hazeState = rememberHazeState()
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    // The Report button shows its label at the top of the list and shrinks to its icon while browsing
    val expanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    // A hairline under the header fades in once cards are scrolling beneath it
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val dividerAlpha by animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "divider")
    // The list's top padding comes from the header's measured height, which arrives after the
    // first layout; jump back to the very top then, so the first card isn't left under the header.
    LaunchedEffect(headerHeight) {
        if (listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
    }

    // No Scaffold top bar: the list runs edge to edge and the frosted header floats over it.
    Scaffold(contentWindowInsets = WindowInsets(0)) { _ ->
        Box(Modifier.fillMaxSize()) {
            PagedItemList(
                state = list,
                empty = EmptyState(
                    icon = Icons.Outlined.Search,
                    title = "Nothing reported yet",
                    text = "Lost or found something on campus? Post it, and we'll look for a match.",
                    action = "Report an item" to onReport,
                ),
                onRefresh = { vm.refresh() },
                onLoadMore = vm::loadMore,
                onOpenItem = onOpenItem,
                listState = listState,
                topInset = headerHeight,
                hazeState = hazeState,
            )

            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                    // Frosted glass: the cards scrolling underneath show through, blurred
                    .hazeBlur(HazeInput.Sources(hazeState), HazeMaterials.thin()),
            ) {
                TopAppBar(
                    title = { Text("LostnFound", fontWeight = FontWeight.SemiBold) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                    actions = {
                        IconButton(onClick = onNotifications) {
                            BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) {
                                Icon(
                                    Icons.Filled.Notifications,
                                    contentDescription = if (unread > 0) "Notifications, $unread unread" else "Notifications",
                                )
                            }
                        }
                        if (me?.isStaff == true) {
                            IconButton(onClick = onStaff) {
                                Icon(Icons.Filled.Shield, contentDescription = "Staff: reports and users")
                            }
                        }
                        IconButton(onClick = onMyClaims) {
                            Icon(Icons.Filled.Inventory2, contentDescription = "My claims")
                        }
                        IconButton(onClick = onMyItems) {
                            Icon(Icons.Filled.Person, contentDescription = "My items")
                        }
                        IconButton(onClick = onSignOut) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                        }
                    },
                )
                me?.takeIf { it.isBlocked }?.let { BlockedBanner(it) }
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = filter == null, onClick = { vm.setFilter(null) }, label = { Text("All") })
                    ItemType.entries.forEach { type ->
                        FilterChip(selected = filter == type, onClick = { vm.setFilter(type) }, label = { Text(type.label) })
                    }
                }
                HorizontalDivider(Modifier.alpha(dividerAlpha), color = MaterialTheme.colorScheme.outlineVariant)
            }

            GlassReportButton(
                hazeState = hazeState,
                expanded = expanded,
                onClick = onReport,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
            )
        }
    }
}

/**
 * The Report button as liquid glass: it bends and blurs the cards behind it, tinted with the brand
 * indigo so the white label stays readable. On phones older than Android 12 it is solid indigo.
 */
@Composable
private fun GlassReportButton(hazeState: HazeState, expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    // The glossy lavender glass the owner picked, the same in both themes: indigo tint and soft
    // highlights over a fixed light base, so it reads the same on light and dark screens.
    val style = remember {
        GlassStyle {
            shape(shape)
            backgroundColor(GlassBase)
            tint(BrandIndigo.copy(alpha = 0.62f))
            fallbackColor(BrandIndigo)
            // Light from the top: a soft sheen across the upper half and a bright rim
            lightPosition(Alignment.TopCenter)
            specularIntensity(0.7f)
            rimHighlight(0.9f, 1.5.dp, 0.5f)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .height(56.dp)
            .hazeGlass(HazeInput.Sources(hazeState), style, interactionSource = interaction)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Report an item" }
            .padding(horizontal = 16.dp)
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White)
        AnimatedVisibility(visible = expanded, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            Text(
                "Report",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 12.dp, end = 4.dp),
            )
        }
    }
}

/** A blocked user can still browse; this says why the Report and claim buttons will refuse them. */
@Composable
private fun BlockedBanner(me: Me) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            "Your account is blocked until ${formatDate(me.blockedUntil.orEmpty())}" +
                (me.blockedReason?.let { ": $it" } ?: "") +
                ". You can browse, but not post, claim or report. If this is a mistake, visit the security desk.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp),
        )
    }
}

/** The light base under the Report button's glass. */
private val GlassBase = Color(0xFFF8F7FF)
