package com.quakemind.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navDeepLink
import androidx.navigation.toRoute
import com.quakemind.feature.alerts.AlertDetailRoute
import com.quakemind.feature.alerts.AlertsRoute
import com.quakemind.feature.analysis.damage.DamageRoute
import com.quakemind.feature.analysis.nlp.NlpRoute
import com.quakemind.feature.analysis.routing.RoutingRoute
import com.quakemind.feature.auth.login.AuthRoute
import com.quakemind.feature.auth.onboarding.OnboardingRoute
import com.quakemind.feature.auth.splash.SplashRoute
import com.quakemind.feature.emergency.safety.SafetyRoute
import com.quakemind.feature.emergency.sos.SosRoute
import com.quakemind.feature.home.HomeRoute
import com.quakemind.feature.map.MapRoute
import com.quakemind.feature.operations.OperationsRoute
import com.quakemind.feature.preparedness.checklist.ChecklistRoute
import com.quakemind.feature.preparedness.risk.RiskRoute
import com.quakemind.feature.profile.ProfileRoute
import com.quakemind.feature.report.ReportRoute
import com.quakemind.feature.auth.password.PasswordChangeRoute
import com.quakemind.feature.server.ServerRoute
import com.quakemind.feature.ilpaketi.IlPaketiRoute as IlPaketiEkrani

@Composable
fun AppNavHost(
    navController: NavHostController,
    onboardingCompleted: Boolean,
    onOnboardingCompleted: () -> Unit,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Seçili sunucuda kayıtlı oturum var mı (J-201). */
    isSignedIn: () -> Boolean = { false },
) {
    // Navigation remembers the graph builder. Read appearance from current state inside destinations.
    val currentDarkTheme = rememberUpdatedState(darkTheme)
    val updateDarkTheme = rememberUpdatedState(onDarkThemeChange)
    NavHost(
        navController = navController,
        startDestination = SplashRoute,
        modifier = modifier,
        enterTransition = {
            if (initialState.destination.isMainDestination() && targetState.destination.isMainDestination()) EnterTransition.None
            else fadeIn(tween(100))
        },
        exitTransition = {
            if (initialState.destination.isMainDestination() && targetState.destination.isMainDestination()) ExitTransition.None
            else fadeOut(tween(80))
        },
        popEnterTransition = { fadeIn(tween(100)) },
        popExitTransition = { fadeOut(tween(80)) },
    ) {
        composable<SplashRoute> {
            SplashRoute(
                onFinished = {
                    // J-201: kayıtlı oturum varsa giriş istenmez. İnternetsiz telefon yeniden
                    // açılınca da SOS kuyruğu çalışır (giriş sunucu ister, kuyruk istemez).
                    val destination = when {
                        !onboardingCompleted -> OnboardingRoute
                        isSignedIn() -> HomeRoute
                        else -> AuthRoute
                    }
                    navController.navigate(destination) {
                        popUpTo(SplashRoute) { inclusive = true }
                    }
                },
            )
        }

        composable<OnboardingRoute> {
            val completeOnboarding = {
                onOnboardingCompleted()
                navController.navigate(AuthRoute) {
                    popUpTo(OnboardingRoute) { inclusive = true }
                    launchSingleTop = true
                }
            }
            OnboardingRoute(
                onContinue = completeOnboarding,
                onSkip = completeOnboarding,
            )
        }

        composable<AuthRoute> {
            AuthRoute(
                onSuccess = {
                    navController.navigate(HomeRoute) { popUpTo(AuthRoute) { inclusive = true } }
                },
                onServer = { navController.navigate(SunucuRoute) },
            )
        }

        composable<HomeRoute> {
            HomeRoute(
                onMap = { navController.navigate(MapRoute()) },
                onReport = { navController.navigate(ReportRoute) },
                onSos = { navController.navigate(SosRoute) },
                onSafety = { navController.navigate(SafetyRoute) },
                onAlerts = { navController.navigate(AlertsRoute) },
                onRouting = { navController.navigate(RoutingRoute) },
                onDamage = { navController.navigate(DamageRoute) },
                onNlp = { navController.navigate(NlpRoute) },
                onRisk = { navController.navigate(RiskRoute) },
                onChecklist = { navController.navigate(ChecklistRoute) },
                onOperations = { navController.navigate(OperationsRoute) },
                onProfile = { navController.navigate(ProfileRoute) },
                onIncident = { navController.navigate(IncidentDetailRoute(it)) },
                onTracking = { navController.navigate(TakipRoute) },
                onTeam = { navController.navigate(EkibimRoute) },
            )
        }

        composable<TakipRoute> {
            com.quakemind.feature.takip.TakipRoute(
                onBack = { navController.popBackStack() },
                onShowOnMap = { lat, lon -> navController.navigate(MapRoute(lat, lon)) },
            )
        }

        composable<EkibimRoute> {
            com.quakemind.feature.ekip.EkibimRoute(
                onBack = { navController.popBackStack() },
                onShowOnMap = { lat, lon -> navController.navigate(MapRoute(lat, lon)) },
            )
        }

        composable<MapRoute>(
            deepLinks = listOf(navDeepLink<MapRoute>(basePath = "quakemind://app/map")),
        ) { backStack ->
            val route = backStack.toRoute<MapRoute>()
            MapRoute(
                onIncident = { navController.navigate(IncidentDetailRoute(it)) },
                focus = if (route.lat != null && route.lng != null) com.quakemind.core.model.GeoPoint(route.lat, route.lng) else null,
            )
        }

        composable<ReportRoute> {
            ReportRoute(
                onPhoto = { navController.navigate(DamageRoute) },
                onBack = { navController.popBackStack() },
            )
        }

        composable<AlertsRoute> {
            AlertsRoute(
                onSelectAlert = { navController.navigate(IncidentDetailRoute(it)) },
            )
        }

        composable<SosRoute> {
            SosRoute(onBack = { navController.popBackStack() })
        }

        composable<IlPaketiRoute> {
            IlPaketiEkrani(onBack = { navController.popBackStack() })
        }

        composable<SunucuRoute> {
            ServerRoute(
                onBack = { navController.popBackStack() },
                onNeedsLogin = {
                    navController.navigate(AuthRoute) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                },
            )
        }

        composable<SifreRoute> { backStack ->
            val route = backStack.toRoute<SifreRoute>()
            PasswordChangeRoute(
                mandatory = route.mandatory,
                onDone = {
                    if (!navController.popBackStack()) {
                        navController.navigate(HomeRoute) { launchSingleTop = true }
                    }
                },
                onLoggedOut = {
                    navController.navigate(AuthRoute) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable<ProfileRoute> {
            ProfileRoute(
                onBack = { navController.popBackStack() },
                onOperations = { navController.navigate(OperationsRoute) },
                onChangePassword = { navController.navigate(SifreRoute(mandatory = false)) },
                onServer = { navController.navigate(SunucuRoute) },
                onProvincePackage = { navController.navigate(IlPaketiRoute) },
                darkTheme = currentDarkTheme.value,
                onDarkThemeChange = updateDarkTheme.value,
            )
        }

        composable<ChecklistRoute> {
            ChecklistRoute(
                onBack = { navController.popBackStack() },
            )
        }

        composable<NlpRoute> {
            NlpRoute(
                onBack = { navController.popBackStack() },
                onReport = { navController.navigate(ReportRoute) },
            )
        }

        composable<DamageRoute> {
            DamageRoute(
                onBack = { navController.popBackStack() },
                onReport = { navController.navigate(ReportRoute) },
            )
        }

        composable<RoutingRoute> {
            RoutingRoute(
                onBack = { navController.popBackStack() },
            )
        }

        composable<RiskRoute> {
            RiskRoute(onBack = { navController.popBackStack() })
        }

        composable<SafetyRoute> {
            SafetyRoute(
                onBack = { navController.popBackStack() },
            )
        }

        composable<OperationsRoute> {
            OperationsRoute(
                onBack = { navController.popBackStack() },
            )
        }

        composable<IncidentDetailRoute>(
            deepLinks = listOf(navDeepLink<IncidentDetailRoute>(basePath = "quakemind://app/incident")),
        ) { backStack ->
            val route = backStack.toRoute<IncidentDetailRoute>()
            AlertDetailRoute(
                id = route.id,
                onBack = { navController.popBackStack() },
                onSafety = { navController.navigate(SafetyRoute) },
                onMap = { navController.navigate(MapRoute()) },
            )
        }
    }
}

private fun NavDestination.isMainDestination(): Boolean =
    hasRoute<HomeRoute>() || hasRoute<MapRoute>() || hasRoute<AlertsRoute>() ||
        hasRoute<ChecklistRoute>() || hasRoute<SosRoute>()
