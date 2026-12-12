package com.obshelper.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.obshelper.mobile.R
import com.obshelper.mobile.di.AppGraph
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.ui.screens.CameraScreen
import com.obshelper.mobile.ui.screens.ChecklistScreen
import com.obshelper.mobile.ui.screens.DevicesScreen
import com.obshelper.mobile.ui.screens.DiagnosticsScreen
import com.obshelper.mobile.ui.screens.HomeScreen
import com.obshelper.mobile.ui.screens.MonitorScreen
import com.obshelper.mobile.ui.screens.PairingScreen
import com.obshelper.mobile.ui.screens.PrompterScreen
import com.obshelper.mobile.ui.screens.SettingsScreen
import com.obshelper.mobile.ui.screens.MoreScreen

@Composable
fun AppRoot(graph: AppGraph) {
    val vm: AppViewModel = viewModel(factory = graph.viewModelFactory)
    val state by vm.state.collectAsStateWithLifecycle()
    val stream by vm.stream.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    LaunchedEffect(state.paired) {
        if (!state.paired && route != Routes.Pair) {
            navController.navigate(Routes.Pair) { popUpTo(0) { inclusive = true } }
        } else if (state.paired && route == Routes.Pair) {
            navController.navigate(Routes.Home) { popUpTo(0) { inclusive = true } }
        }
    }

    Scaffold(
        bottomBar = {
            if (state.paired && route in Routes.main) {
                MainBottomBar(current = route ?: Routes.Home) { target ->
                    if (target != route) {
                        navController.navigate(target) {
                            popUpTo(Routes.Home) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = if (state.paired) Routes.Home else Routes.Pair,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            composable(Routes.Pair) { PairingScreen(vm) }
            composable(Routes.Home) { HomeScreen(vm, state) }
            composable(Routes.Camera) { CameraScreen(vm, state, stream) }
            composable(Routes.Monitor) { MonitorScreen(vm, state) }
            composable(Routes.Prompter) { PrompterScreen(vm, state) }
            composable(Routes.More) {
                MoreScreen(
                    onDevices = { navController.navigate(Routes.Devices) },
                    onDiagnostics = { navController.navigate(Routes.Diagnostics) },
                    onChecklist = { navController.navigate(Routes.Checklist) },
                    onSettings = { navController.navigate(Routes.Settings) },
                )
            }
            composable(Routes.Devices) { DevicesScreen(vm, state) }
            composable(Routes.Diagnostics) { DiagnosticsScreen(vm, state) }
            composable(Routes.Checklist) { ChecklistScreen(vm, state, stream) }
            composable(Routes.Settings) { SettingsScreen(vm, state) }
        }
    }
}

@Composable
private fun MainBottomBar(current: String, onSelect: (String) -> Unit) {
    val items = listOf(
        Routes.Home to R.string.nav_home,
        Routes.Camera to R.string.nav_camera,
        Routes.Monitor to R.string.nav_monitor,
        Routes.Prompter to R.string.nav_prompter,
        Routes.More to R.string.nav_more,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (route, label) ->
            val selected = route == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(route) }
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(12.dp),
                    )
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
