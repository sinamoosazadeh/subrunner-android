package ir.subrunner

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import ir.subrunner.features.connection.ConnectionScreen
import ir.subrunner.features.health.HealthScreen
import ir.subrunner.features.home.HomeScreen
import ir.subrunner.features.imports.ImportScreen
import ir.subrunner.features.logs.LogsScreen
import ir.subrunner.features.passed.PassedScreen
import ir.subrunner.features.results.ResultsScreen
import ir.subrunner.features.settings.SettingsScreen
import ir.subrunner.features.sources.SourcesScreen
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.SubRunnerTheme
import ir.subrunner.ui.applyLanguageChoice

object Routes {
    const val HOME = "home"
    const val PASSED = "passed"
    const val IMPORT = "import"
    const val SOURCES = "sources"
    const val SETTINGS = "settings"
    const val CONNECTION = "connection"
    const val RESULTS = "results"
    const val HEALTH = "health"
    const val LOGS = "logs"
}

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()
            LaunchedEffect(settings.language) { applyLanguageChoice(settings.language) }
            SubRunnerTheme(theme = settings.theme) {
                if (settings.disclosureAccepted) {
                    AppRoot(viewModel)
                } else {
                    DisclosureScreen(onAccept = viewModel::acceptDisclosure)
                }
            }
        }
    }
}

@Composable
private fun AppRoot(viewModel: AppViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result -> viewModel.onConsentResult(result.resultCode == android.app.Activity.RESULT_OK) }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(viewModel.consentRequest) {
        val request: Intent? = viewModel.consentRequest
        if (request != null) consentLauncher.launch(request)
    }

    val tabs = listOf(
        Triple(Routes.HOME, R.string.nav_home, Icons.Rounded.Shield),
        Triple(Routes.PASSED, R.string.nav_passed, Icons.Rounded.CheckCircle),
        Triple(Routes.IMPORT, R.string.nav_import, Icons.Rounded.CloudDownload),
        Triple(Routes.SOURCES, R.string.nav_sources, Icons.Rounded.Dns),
        Triple(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings),
    )

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { (route, labelRes, icon) ->
                    val selected = backStack?.destination?.hierarchy?.any { it.route == route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.HOME) {
                HomeScreen(viewModel) { route -> navController.navigate(route) }
            }
            composable(Routes.PASSED) { PassedScreen(viewModel) }
            composable(Routes.IMPORT) { ImportScreen(viewModel) }
            composable(Routes.SOURCES) { SourcesScreen(viewModel) }
            composable(Routes.SETTINGS) {
                SettingsScreen(viewModel) { route -> navController.navigate(route) }
            }
            composable(Routes.CONNECTION) { ConnectionScreen(viewModel) }
            composable(Routes.RESULTS) { ResultsScreen(viewModel) }
            composable(Routes.HEALTH) { HealthScreen(viewModel) }
            composable(Routes.LOGS) { LogsScreen(viewModel) }
        }
    }
}

@Composable
private fun DisclosureScreen(onAccept: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.disclosure_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(stringResource(R.string.disclosure_body), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onAccept, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.disclosure_accept))
        }
        Text(
            stringResource(R.string.logs_redacted),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Engine ${BuildConfig.SING_BOX_VERSION} · ${BuildConfig.BUILD_CHANNEL}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(Icons.Rounded.Bolt, contentDescription = null)
    }
}
