package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.main.MainAction

// === V2Plus: orange refresh color for the toolbar button ===
private val V2PLUS_REFRESH_TINT = Color(0xFFFF9800)

/**
 * V2Plus top bar: app title, drawer menu button and a single orange "refresh servers"
 * action. Search, import and the overflow menu are intentionally not part of the
 * locked-down V2Plus UI.
 */
@Composable
fun MainTopBar(
    isLoading: Boolean,
    onMenuClick: () -> Unit,
    onRefreshServers: () -> Unit,
    onAction: (MainAction) -> Unit,
    onMoreMenuAction: (MainMoreMenuAction) -> Unit = {},
    showSearch: Boolean = false,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onSearchClose: () -> Unit = {},
    onSearchToggle: (Boolean) -> Unit = {}
) {
    AppTopBar(
        title = stringResource(R.string.app_name),
        onBackClick = {},
        isLoading = isLoading,
        isSearchActive = false,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        onSearchClose = onSearchClose,
        navigationIcon = {
            IconButton(onClick = onMenuClick) {
                Icon(
                    painterResource(R.drawable.ic_menu_24dp),
                    contentDescription = stringResource(R.string.acc_open_menu)
                )
            }
        },
        actions = {
            // === V2Plus: orange refresh servers button ===
            Box(modifier = Modifier.wrapContentSize(Alignment.TopEnd)) {
                IconButton(onClick = onRefreshServers) {
                    Icon(
                        painterResource(R.drawable.ic_refresh_24dp),
                        contentDescription = stringResource(R.string.refresh_servers),
                        tint = V2PLUS_REFRESH_TINT,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    )
}
