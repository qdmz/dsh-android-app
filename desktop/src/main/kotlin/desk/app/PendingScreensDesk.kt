package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.EmptyBox

/** 桌面版暂未提供的页面（依赖安卓 WebView 等，后续版本用桌面方式重做）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeskPendingScreen(title: String, why: String) {
    Scaffold(topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { DrawerButton() }) }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
            EmptyBox(why, Icons.Default.Construction, L.t("桌面版后续版本提供", "Coming in a later desktop version"))
        }
    }
}

