package com.sellerorders.app.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFFFFB84D), secondary = Color(0xFF9FB3C8))
        else -> lightColorScheme(primary = Color(0xFF232F3E), secondary = Color(0xFFC77700))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun App(vm: OrdersViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    AppTheme {
        when (val screen = state.screen) {
            Screen.List -> OrderListScreen(state, vm)
            is Screen.Detail -> {
                BackHandler { vm.back() }
                OrderDetailScreen(state, screen.orderId, vm, onBack = vm::back, onOpenMessage = { vm.openMessage(it, screen) })
            }
            Screen.Articles -> {
                BackHandler { vm.back() }
                ArticlesScreen(state, vm)
            }
            Screen.Messages -> {
                BackHandler { vm.back() }
                MessagesScreen(state, vm)
            }
            is Screen.Message -> {
                BackHandler { vm.back() }
                MessageDetailScreen(state, screen.messageId, vm)
            }
            Screen.Settings -> {
                if (state.isConfigured) BackHandler { vm.back() }
                SettingsScreen(
                    initial = state.settings,
                    canGoBack = state.isConfigured,
                    onBack = vm::back,
                    onSave = vm::saveSettings,
                )
            }
        }
    }
}
