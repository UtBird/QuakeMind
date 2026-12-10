package com.quakemind

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quakemind.feature.auth.password.SessionGateViewModel
import com.quakemind.feature.server.ServerBannerViewModel
import com.quakemind.navigation.AppNavHost
import com.quakemind.navigation.AuthRoute
import com.quakemind.navigation.OnboardingRoute
import com.quakemind.navigation.SifreRoute
import com.quakemind.navigation.SplashRoute
import com.quakemind.navigation.MapRoute
import com.quakemind.navigation.components.QuakeBottomBar
import com.quakemind.navigation.components.defaultBottomDestinations

@Composable
fun QuakeMindApp(
    onboardingCompleted: Boolean,
    onOnboardingCompleted: () -> Unit,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    val bottomItems = remember { defaultBottomDestinations() }
    val showBottomBar = bottomItems.any { it.matches(destination) }
    val fullScreenMap = destination?.hasRoute<MapRoute>() == true
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // G-03: geçici şifreli hesap hangi ekranda olursa olsun şifre ekranına gider.
    val gate: SessionGateViewModel = hiltViewModel()
    val mustChangePassword by gate.mustChangePassword.collectAsStateWithLifecycle()
    LaunchedEffect(mustChangePassword, destination) {
        val here = destination ?: return@LaunchedEffect
        val exempt = here.hasRoute<SifreRoute>() || here.hasRoute<SplashRoute>() ||
            here.hasRoute<OnboardingRoute>() || here.hasRoute<AuthRoute>()
        if (mustChangePassword && !exempt) {
            navController.navigate(SifreRoute(mandatory = true)) { launchSingleTop = true }
        }
    }

    // J-201: oturum düşerse (yenileme 401, çıkış, oturumsuz sunucuya geçiş) giriş ekranına dön.
    val signedIn by gate.signedIn.collectAsStateWithLifecycle()
    LaunchedEffect(signedIn, destination) {
        val here = destination ?: return@LaunchedEffect
        val open = here.hasRoute<SplashRoute>() || here.hasRoute<OnboardingRoute>() ||
            here.hasRoute<AuthRoute>() || here.hasRoute<com.quakemind.navigation.SunucuRoute>()
        if (!signedIn && !open) {
            navController.navigate(AuthRoute) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    // G-13: tek canlı akış, yalnız uygulama ön plandayken ve oturum varken. Sunucu değişince yeniden.
    val liveModel: com.quakemind.feature.canli.CanliAkisViewModel = hiltViewModel()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    val bannerModel: ServerBannerViewModel = hiltViewModel()
    val activeServer by bannerModel.active.collectAsStateWithLifecycle()
    // Android 17: seçili sunucu yerelse yerel ağ izni (yoksa laptopa hiçbir istek gitmez).
    val localNetworkContext = androidx.compose.ui.platform.LocalContext.current
    val localNetworkPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(activeServer.id) {
        if (activeServer.yerel && com.quakemind.feature.server.yerelAgIzniGerekli(localNetworkContext)) {
            localNetworkPermission.launch(com.quakemind.feature.server.YEREL_AG_IZNI)
        }
    }
    LaunchedEffect(signedIn, activeServer.id) {
        if (signedIn) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { liveModel.calis() }
        }
    }

    // A-P1/A-P9: yakındaki telefonlarla taşıma; kullanıcı açtıysa ve uygulama ön plandayken.
    val yakinModel: com.quakemind.feature.p2p.YakinViewModel = hiltViewModel()
    val yakinAcik by yakinModel.acik.collectAsStateWithLifecycle()
    LaunchedEffect(yakinAcik) {
        if (yakinAcik) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { yakinModel.calis() }
        }
    }

    // A-10: yerel sunucudayken harita zemini kendi altlığımızdan (internetsiz de çalışır).
    val altlikModel: com.quakemind.feature.map.altlik.AltlikViewModel = hiltViewModel()
    val altlikBolgeleri by altlikModel.bolgeler.collectAsStateWithLifecycle()
    val koyuZemin = MaterialTheme.colorScheme.background.luminance() < .5f
    val zemin = remember(altlikBolgeleri, koyuZemin) {
        if (altlikBolgeleri.isEmpty()) null
        else com.quakemind.feature.map.altlik.AltlikCizici(
            altlikBolgeleri,
            if (koyuZemin) com.quakemind.feature.map.altlik.AltlikRenkleri.KOYU else com.quakemind.feature.map.altlik.AltlikRenkleri.ACIK,
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(com.quakemind.feature.map.altlik.LocalAltlikZemini provides zemin) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) QuakeBottomBar(bottomItems, destination, onNavigate = { route ->
                navController.navigate(route) {
                    popUpTo(com.quakemind.navigation.HomeRoute) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            // A-3: yerel sunucudayken hangi sunucuya bağlı olduğu her ekranda görünür. Şerit durum
            // çubuğunun altına oturur; ekranların kendi durum çubuğu boşluğu tüketilir.
            if (activeServer.yerel) {
                androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.Text(
                        "Yerel sunucu · " + activeServer.tabanUrl.removePrefix("https://").trimEnd('/'),
                        modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            AppNavHost(
                navController = navController,
                onboardingCompleted = onboardingCompleted,
                onOnboardingCompleted = onOnboardingCompleted,
                darkTheme = darkTheme,
                onDarkThemeChange = onDarkThemeChange,
                isSignedIn = gate::signedInNow,
                modifier = Modifier
                    .then(if (activeServer.yerel) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)
                    .then(if (fullScreenMap) Modifier else Modifier.widthIn(max = 840.dp))
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = if (fullScreenMap) 0.dp else if (showBottomBar) padding.calculateBottomPadding() else systemBottom)
                    .imePadding(),
            )
        }
    }
    }
}
