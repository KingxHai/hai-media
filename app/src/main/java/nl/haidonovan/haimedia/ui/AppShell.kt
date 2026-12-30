package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicVideo
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.ServerInfo
import nl.haidonovan.haimedia.data.Session
import nl.haidonovan.haimedia.data.SortOption
import nl.haidonovan.haimedia.ui.diepte.HaiMotion
import nl.haidonovan.haimedia.ui.diepte.LocalLowEnd
import nl.haidonovan.haimedia.ui.diepte.LocalNavScope
import nl.haidonovan.haimedia.ui.diepte.LocalReduceMotion
import nl.haidonovan.haimedia.ui.diepte.LocalSharedScope
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.diepte.animationsRemoved
import nl.haidonovan.haimedia.ui.diepte.isLowEndDevice
import nl.haidonovan.haimedia.ui.home.GetijScreen
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

// --- Routes -------------------------------------------------------------------------------

object Routes {
    const val HOME = "stroom"
    const val LIBRARIES = "bibliotheek"
    const val SEARCH = "zoek"
    /** Tabblad Aanvragen (Jellyseerr). */
    const val REQUESTS = "verzoeken"
    const val ME = "ik"
    const val FAVORITES = "favorieten"
    const val SETTINGS = "instellingen"
    const val LIBRARY = "library/{id}?name={name}&type={type}&sort={sort}&unplayed={unplayed}"
    /** Id voor een lijst over alle bibliotheken heen (home "alles →" bij de filters Alles/Films/Series). */
    const val ALL_LIBRARIES = "alles"
    const val ITEM = "item/{id}?play={play}"
    const val PERSON = "person/{id}"
    const val NEXT_UP = "volgende?lib={lib}"
    /** Ik → Mijn aanvragen (Jellyseerr). */
    const val MY_REQUESTS = "aanvragen"
    /** Ik → Logboek (wat je keek + cijfers). */
    const val LOGBOEK = "logboek"
    /** Ik → Beheer (alleen beheerders): nu bezig, statistieken, server. */
    const val ADMIN = "beheer"
    /** Ik → Startpagina (rijen aan/uit, volgorde, eigen rijen). */
    const val STARTPAGINA = "startpagina"
    /** Ik → Downloads (en automatisch als je offline start). */
    const val DOWNLOADS = "downloads"
    /** "alles →" van een eigen rij. */
    const val SHELF = "rij/{id}"
    /** Aanvragen → titelpagina van een Jellyseerr-titel. */
    const val SEERR_TITLE = "verzoeken/titel/{type}/{id}"
    /** Aanvragen → grid ("alles →", genre/studio/zender, collectie). */
    const val SEERR_BROWSE = "verzoeken/lijst?src={src}&title={title}"

    fun library(lib: BaseItemDto, sort: SortOption? = null, unplayed: Boolean = false) =
        library(lib.id.toString(), lib.name.orEmpty(), lib.collectionType, sort, unplayed)
    fun library(id: String, name: String, type: CollectionType?, sort: SortOption?, unplayed: Boolean) =
        "library/$id?name=${Uri.encode(name)}&type=${type?.serialName.orEmpty()}&sort=${sort?.name.orEmpty()}&unplayed=$unplayed"
    fun item(id: UUID, play: Boolean = false) = "item/$id?play=$play"
    fun person(id: UUID) = "person/$id"
    fun nextUp(lib: UUID?) = "volgende?lib=${lib?.toString().orEmpty()}"
}

/** Wat de app overal nodig heeft om te navigeren en af te spelen. */
class Nav(private val nav: NavHostController, val playTracks: (UUID, Long, Int?, Int?) -> Unit) {
    /** Afspelen met automatische spoorkeuze (taalvoorkeuren). */
    fun play(id: UUID, startMs: Long) = playTracks(id, startMs, null, null)
    /** Tik: duik naar de detailpagina. */
    fun open(id: UUID, origin: String = "", imageUrl: String? = null) { nl.haidonovan.haimedia.ui.diepte.DiveOrigin.set(id, origin, imageUrl); nav.navigate(Routes.item(id)) }
    /** Lang drukken: duik door en start meteen het afspelen (detail ligt eronder, terug = bovenkomen). */
    fun dive(id: UUID, origin: String = "", imageUrl: String? = null) { nl.haidonovan.haimedia.ui.diepte.DiveOrigin.set(id, origin, imageUrl); nav.navigate(Routes.item(id, play = true)) }
    fun openPerson(id: UUID) = nav.navigate(Routes.person(id))
    fun library(lib: BaseItemDto, sort: SortOption? = null, unplayed: Boolean = false) = nav.navigate(Routes.library(lib, sort, unplayed))
    /** Lijst over alle bibliotheken heen; [type] MOVIES = alleen films, TVSHOWS = alleen series, null = beide. */
    fun allLibraries(name: String, type: CollectionType?, sort: SortOption?, unplayed: Boolean = false) =
        nav.navigate(Routes.library(Routes.ALL_LIBRARIES, name, type, sort, unplayed))
    fun back() = nav.popBackStack()
    fun top(route: String) {
        if (route == Routes.HOME) { nav.popBackStack(Routes.HOME, false); return }
        nav.navigate(route) { popUpTo(Routes.HOME) { saveState = true }; launchSingleTop = true; restoreState = true }
    }
    fun favorites() = nav.navigate(Routes.FAVORITES)
    fun settings() = nav.navigate(Routes.SETTINGS)
    /** Volledige lijst "Volgende afleveringen" (optioneel binnen één bibliotheek). */
    fun nextUp(libraryId: UUID?) = nav.navigate(Routes.nextUp(libraryId))
    fun myRequests() = nav.navigate(Routes.MY_REQUESTS)
    /** Zoeken in de eigen bibliotheek (knop bij Bibliotheek). */
    fun search() = nav.navigate(Routes.SEARCH)
    fun logboek() = nav.navigate(Routes.LOGBOEK)
    fun admin() = nav.navigate(Routes.ADMIN)
    fun downloads() = nav.navigate(Routes.DOWNLOADS) { launchSingleTop = true }
    fun startpagina() = nav.navigate(Routes.STARTPAGINA)
    fun shelf(id: String) = nav.navigate("rij/${Uri.encode(id)}")
    /** Titelpagina van een Jellyseerr-resultaat. */
    fun seerrTitle(r: nl.haidonovan.haimedia.data.SeerrResult) {
        nl.haidonovan.haimedia.ui.seerr.SeerrPreview.put(r)
        nav.navigate("verzoeken/titel/${r.type.api}/${r.tmdbId}")
    }
    fun seerrBrowse(src: nl.haidonovan.haimedia.data.BrowseSource, title: String) =
        nav.navigate("verzoeken/lijst?src=${Uri.encode(src.encode())}&title=${Uri.encode(title)}")
}

// --- Gedeelde shell-gegevens (bibliotheken, server, gebruiker) -------------------------------

data class ShellData(
    val views: List<BaseItemDto> = emptyList(),
    val server: ServerInfo? = null,
    val userName: String = "",
    val avatarUrl: String? = null,
    /** Jellyfin-beheerder (Policy.IsAdministrator): toont Ik → Beheer. */
    val isAdmin: Boolean = false,
)

class ShellViewModel(private val library: LibraryRepository, private val session: Session, private val images: ImageUrls) : ViewModel() {
    val state = MutableStateFlow(ShellData(userName = session.userName, avatarUrl = images.user(session.userId, null)))

    init { load() }

    fun load() {
        viewModelScope.launch {
            runCatching { library.views() }.onSuccess { v -> state.value = state.value.copy(views = v) }
        }
        viewModelScope.launch {
            runCatching { library.serverInfo() }.onSuccess { s ->
                state.value = state.value.copy(server = s)
                nl.haidonovan.haimedia.data.ServerBrand.set(s.name)
            }
        }
        viewModelScope.launch {
            runCatching { library.currentUser() }.onSuccess { u ->
                state.value = state.value.copy(userName = u.name ?: session.userName, avatarUrl = u.primaryImageTag?.let { images.user(session.userId, it) },
                    isAdmin = u.policy?.isAdministrator == true)
            }
        }
    }
}

fun libraryIcon(type: CollectionType?): ImageVector = when (type) {
    CollectionType.MOVIES -> Icons.Filled.Movie
    CollectionType.TVSHOWS -> Icons.Filled.Tv
    CollectionType.MUSIC -> Icons.Filled.MusicNote
    CollectionType.MUSICVIDEOS -> Icons.Filled.MusicVideo
    CollectionType.LIVETV -> Icons.Filled.LiveTv
    CollectionType.HOMEVIDEOS -> Icons.Filled.VideoLibrary
    CollectionType.PHOTOS -> Icons.Filled.PhotoLibrary
    CollectionType.BOXSETS -> Icons.Filled.ViewModule
    CollectionType.PLAYLISTS -> Icons.AutoMirrored.Filled.PlaylistPlay
    CollectionType.BOOKS -> Icons.AutoMirrored.Filled.MenuBook
    else -> Icons.Filled.Folder
}

// --- De app ------------------------------------------------------------------------------

data class NavEntry(val key: String, val label: String, val icon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/** Hoofdscherm na inloggen: onderbalk (telefoon) of smalle rail (TV) + alle lagen. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun HaiApp(jellyfin: JellyfinRepository, library: LibraryRepository, session: Session, onPlay: (UUID, Long, Int?, Int?) -> Unit) {
    val images = remember(session.serverUrl) { ImageUrls(session.serverUrl) }
    val ctx = LocalContext.current
    val reduce = remember { ctx.animationsRemoved() }
    val lowEnd = remember { ctx.isLowEndDevice() }
    CompositionLocalProvider(LocalImages provides images, LocalReduceMotion provides reduce, LocalLowEnd provides lowEnd) {
        val shellVm = viewModel(key = "shell-${session.serverUrl}-${session.userId}") { ShellViewModel(library, session, images) }
        val shell by shellVm.state.collectAsState()
        val navController = rememberNavController()
        val nav = remember(navController) { Nav(navController, onPlay) }
        val tv = LocalIsTv.current
        val scope = rememberCoroutineScope()
        var confirmLogout by remember { mutableStateOf(false) }
        val seerr = nl.haidonovan.haimedia.ui.seerr.rememberSeerr()
        val logout = { confirmLogout = true }

        val entry by navController.currentBackStackEntryAsState()
        val route = entry?.destination?.route
        val section = when (route) {
            Routes.HOME -> Routes.HOME
            Routes.LIBRARIES, Routes.LIBRARY -> Routes.LIBRARIES
            Routes.NEXT_UP -> Routes.HOME
            Routes.SEARCH -> Routes.LIBRARIES
            Routes.REQUESTS, Routes.MY_REQUESTS, Routes.SEERR_TITLE, Routes.SEERR_BROWSE -> Routes.REQUESTS
            Routes.ME, Routes.FAVORITES, Routes.MY_REQUESTS, Routes.SETTINGS, Routes.DOWNLOADS, Routes.ADMIN -> Routes.ME
            else -> null
        }
        // Aanvragen-tabblad kan uit (Ik → Aanvragen) voor wie geen Jellyseerr/Overseerr heeft
        val seerrLink by seerr.link.collectAsState(initial = null)
        val showRequests = seerrLink?.showTab != false
        val navItems = listOfNotNull(
            NavEntry(Routes.HOME, "Home", Icons.Filled.Home, section == Routes.HOME) { nav.top(Routes.HOME) },
            NavEntry(Routes.LIBRARIES, tr("Bibliotheek", "Library"), Icons.Filled.VideoLibrary, section == Routes.LIBRARIES) { nav.top(Routes.LIBRARIES) },
            if (showRequests) NavEntry(Routes.REQUESTS, tr("Aanvragen", "Requests"), Icons.Filled.AddCircle, section == Routes.REQUESTS) { nav.top(Routes.REQUESTS) } else null,
            NavEntry(Routes.ME, tr("Ik", "Me"), Icons.Filled.Person, section == Routes.ME) { nav.top(Routes.ME) },
        )
        val showNav = section != null
        // Offline: rustige banner met route naar Downloads; bij een offline start één keer automatisch daarheen
        val offline by nl.haidonovan.haimedia.download.Connectivity.offline.collectAsState()
        val downloads by nl.haidonovan.haimedia.download.Downloads.entries.collectAsState()
        val hasDownloads = downloads.any { it.status == nl.haidonovan.haimedia.download.DownloadStatus.DONE }
        androidx.compose.runtime.LaunchedEffect(offline, hasDownloads, route) {
            if (offline && hasDownloads && !nl.haidonovan.haimedia.download.Downloads.autoRouted && route == Routes.HOME) {
                nl.haidonovan.haimedia.download.Downloads.autoRouted = true
                nav.downloads()
            }
        }
        // Tik op "Staat klaar"-melding: de titel openen (of Mijn aanvragen als Jellyseerr de Jellyfin-id nog niet had)
        val openSeerr by nl.haidonovan.haimedia.ui.seerr.RequestWatch.openRequest.collectAsState()
        androidx.compose.runtime.LaunchedEffect(openSeerr) {
            val v = openSeerr ?: return@LaunchedEffect
            nl.haidonovan.haimedia.ui.seerr.RequestWatch.openRequest.value = null
            val id = runCatching { java.util.UUID.fromString(Regex("^(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})$").replace(v, "$1-$2-$3-$4-$5")) }.getOrNull()
            if (id != null) nav.open(id) else nav.myRequests()
        }
        val openRequest by nl.haidonovan.haimedia.download.Downloads.openRequest.collectAsState()
        androidx.compose.runtime.LaunchedEffect(openRequest) {
            if (openRequest) { nl.haidonovan.haimedia.download.Downloads.openRequest.value = false; nav.downloads() }
        }
        val showBanner = offline && route != Routes.DOWNLOADS && !tv

        androidx.compose.runtime.CompositionLocalProvider(LocalIsAdmin provides shell.isAdmin) {
        Box(Modifier.fillMaxSize().background(HaiColors.screenBrush)) {
            if (tv) {
                // Eén vaste plek voor de NavHost, anders wordt hij bij detail ↔ top-level opnieuw opgebouwd
                // A new page that doesn't place focus itself (Settings, Admin, Favorites, …) would leave the D-pad
                // focus in the rail or nowhere: hand it to the page once it has something focusable (~4 s max).
                val contentFocus = remember { FocusRequester() }
                var contentHasFocus by remember { mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(entry?.id) {
                    // The old page (with the focused button) lingers during the transition, then focus falls into
                    // the rail; so only stop once the page has focus after the transition (~600 ms)
                    repeat(27) { i ->
                        kotlinx.coroutines.delay(150)
                        if (contentHasFocus) { if (i >= 4) return@LaunchedEffect }
                        else runCatching { contentFocus.requestFocus() }
                    }
                }
                Box(Modifier.fillMaxSize().padding(start = if (showNav) RailCollapsed else 0.dp)
                    .focusRequester(contentFocus).onFocusChanged { contentHasFocus = it.hasFocus }.focusGroup()) {
                    NavGraph(navController, nav, jellyfin, library, session, shell, logout)
                    if (showBanner) nl.haidonovan.haimedia.ui.downloads.OfflineBanner({ nav.downloads() }, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
                }
                if (showNav) TvRail(shell, navItems)
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { NavGraph(navController, nav, jellyfin, library, session, shell, logout) }
                    if (showBanner) nl.haidonovan.haimedia.ui.downloads.OfflineBanner({ nav.downloads() },
                        if (showNav) Modifier else Modifier.navigationBarsPadding())
                    if (showNav) BottomBar(navItems)
                }
            }
        }
        }

        if (confirmLogout) AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(tr("Uitloggen?", "Sign out?")) },
            text = { Text(tr("Je meldt je af bij ${shell.server?.name ?: "de server"}. Je kunt daarna opnieuw inloggen.", "You will be signed out of ${shell.server?.name ?: "the server"}. You can sign in again afterwards.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    scope.launch { library.clearCache(); seerr.unlink(); jellyfin.logout() }
                }) { Text(tr("Uitloggen", "Sign out"), color = HaiColors.Koraal) }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(tr("Annuleren", "Cancel")) } },
            containerColor = HaiColors.Diep2,
            shape = RoundedCornerShape(28.dp),
        )
    }
}

/**
 * Lagen in plaats van pagina's: dieper gaan = de oude laag zakt weg (0.94, vervaagt), de nieuwe drijft omhoog;
 * terug = bovenkomen. Met "animaties verwijderen" alleen een korte cross-fade.
 */
private fun layerEnter(reduce: Boolean): EnterTransition =
    if (reduce) fadeIn(tween(120)) else fadeIn(tween(260)) + scaleIn(spring(HaiMotion.DAMPING, 300f), initialScale = 1.04f)
private fun layerExit(reduce: Boolean): ExitTransition =
    if (reduce) fadeOut(tween(100)) else fadeOut(tween(220)) + scaleOut(spring(HaiMotion.DAMPING, 300f), targetScale = HaiMotion.SUNKEN_SCALE)
private fun layerPopEnter(reduce: Boolean): EnterTransition =
    if (reduce) fadeIn(tween(120)) else fadeIn(tween(260)) + scaleIn(spring(HaiMotion.DAMPING, 300f), initialScale = HaiMotion.SUNKEN_SCALE)
private fun layerPopExit(reduce: Boolean): ExitTransition =
    if (reduce) fadeOut(tween(100)) else fadeOut(tween(200)) + scaleOut(spring(HaiMotion.DAMPING, 300f), targetScale = 1.04f)

/** Tussen tabbladen: alleen een fade (geen diepteverschil). */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean {
    val tabs = setOf(Routes.HOME, Routes.LIBRARIES, Routes.REQUESTS, Routes.ME)
    return initialState.destination.route in tabs && targetState.destination.route in tabs
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NavGraph(
    navController: NavHostController, nav: Nav, jellyfin: JellyfinRepository, library: LibraryRepository,
    session: Session, shell: ShellData, onLogout: () -> Unit,
) {
    // Zwakke apparaten: ook de laag-overgangen alleen als cross-fade (geen schaal over het hele scherm)
    val reduce = LocalReduceMotion.current || LocalLowEnd.current
    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedScope provides this) {
            NavHost(
                navController, startDestination = Routes.HOME,
                enterTransition = { if (isTabSwitch()) fadeIn(tween(180)) else layerEnter(reduce) },
                exitTransition = { if (isTabSwitch()) fadeOut(tween(140)) else layerExit(reduce) },
                popEnterTransition = { if (isTabSwitch()) fadeIn(tween(180)) else layerPopEnter(reduce) },
                popExitTransition = { if (isTabSwitch()) fadeOut(tween(140)) else layerPopExit(reduce) },
            ) {
                fun layer(route: String, args: List<androidx.navigation.NamedNavArgument> = emptyList(), content: @Composable (NavBackStackEntry) -> Unit) =
                    composable(route, arguments = args) { e ->
                        CompositionLocalProvider(LocalNavScope provides this) { content(e) }
                    }
                layer(Routes.HOME) { GetijScreen(library, nav, shell, onProfile = { nav.top(Routes.ME) }) }
                layer(Routes.LIBRARIES) { LibrariesScreen(library, shell, nav) }
                layer(Routes.SEARCH) { SearchScreen(library, nav) }
                layer(Routes.REQUESTS) { nl.haidonovan.haimedia.ui.seerr.RequestScreen(nav, library, session.userName) }
                layer(Routes.SEERR_TITLE, listOf(navArgument("type") { type = NavType.StringType }, navArgument("id") { type = NavType.IntType })) { e ->
                    nl.haidonovan.haimedia.ui.seerr.SeerrTitleScreen(
                        nav, if (e.arguments?.getString("type") == "tv") nl.haidonovan.haimedia.data.SeerrMediaType.TV else nl.haidonovan.haimedia.data.SeerrMediaType.MOVIE,
                        e.arguments?.getInt("id") ?: 0, session.userName,
                    )
                }
                layer(Routes.SEERR_BROWSE, listOf(navArgument("src") { type = NavType.StringType; defaultValue = "" }, navArgument("title") { type = NavType.StringType; defaultValue = "" })) { e ->
                    nl.haidonovan.haimedia.ui.seerr.SeerrBrowseScreen(nav, e.arguments?.getString("src").orEmpty(), e.arguments?.getString("title").orEmpty())
                }
                layer(Routes.ME) { MeScreen(session, shell, nav, onLogout) }
                layer(Routes.FAVORITES) { FavoritesScreen(library, nav) }
                layer(Routes.SETTINGS) { SettingsPage(session, nav) }
                layer(Routes.STARTPAGINA) { nl.haidonovan.haimedia.ui.startpagina.StartpaginaScreen(library, shell, nav) }
                layer(Routes.SHELF) { e -> nl.haidonovan.haimedia.ui.startpagina.ShelfGridScreen(library, e.arguments?.getString("id").orEmpty(), nav) }
                layer(Routes.DOWNLOADS) { nl.haidonovan.haimedia.ui.downloads.DownloadsScreen(nav) }
                layer(Routes.LOGBOEK) { nl.haidonovan.haimedia.ui.logboek.LogboekScreen(library, nav) }
                layer(Routes.ADMIN) {
                    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as nl.haidonovan.haimedia.HaiMediaApp
                    val repo = remember { nl.haidonovan.haimedia.data.AdminRepository(app.jellyfin) }
                    val myDevice by androidx.compose.runtime.produceState("") { value = app.session.deviceId() }
                    nl.haidonovan.haimedia.ui.admin.AdminScreen(repo, app.freed, onBack = { nav.back() }, openItem = { nav.open(it) }, myId = session.userId, myDevice = myDevice)
                }
                layer(Routes.MY_REQUESTS) { nl.haidonovan.haimedia.ui.seerr.MyRequestsScreen(nav, session.userName) }
                layer(Routes.NEXT_UP, listOf(navArgument("lib") { type = NavType.StringType; defaultValue = "" })) { e ->
                    NextUpScreen(library, nav, e.arguments?.getString("lib")?.takeIf { it.isNotEmpty() }?.let(UUID::fromString))
                }
                layer(
                    Routes.LIBRARY,
                    listOf(
                        navArgument("id") { type = NavType.StringType },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("type") { type = NavType.StringType; defaultValue = "" },
                        navArgument("sort") { type = NavType.StringType; defaultValue = "" },
                        navArgument("unplayed") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { e ->
                    val a = e.arguments
                    LibraryScreen(
                        library, nav,
                        libraryId = a?.getString("id")?.takeIf { it != Routes.ALL_LIBRARIES }?.let(UUID::fromString),
                        name = a?.getString("name").orEmpty(),
                        collectionType = a?.getString("type")?.takeIf { it.isNotEmpty() }?.let { t -> CollectionType.entries.firstOrNull { it.serialName == t } },
                        initialSort = a?.getString("sort")?.takeIf { it.isNotEmpty() }?.let { s -> SortOption.entries.firstOrNull { it.name == s } },
                        initialUnplayed = a?.getBoolean("unplayed") == true,
                    )
                }
                layer(Routes.ITEM, listOf(navArgument("id") { type = NavType.StringType }, navArgument("play") { type = NavType.BoolType; defaultValue = false })) { e ->
                    DetailScreen(library, UUID.fromString(e.arguments?.getString("id")), nav, autoPlay = e.arguments?.getBoolean("play") == true)
                }
                layer(Routes.PERSON) { e -> PersonScreen(library, UUID.fromString(e.arguments?.getString("id")), nav) }
            }
        }
    }
}

// --- Onderbalk (telefoon) -----------------------------------------------------------------

@Composable
private fun BottomBar(items: List<NavEntry>) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(HaiColors.Abyss.copy(alpha = 0.92f), HaiColors.BgBottom)))
            .navigationBarsPadding().padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        items.forEach { e ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .selectable(selected = e.selected, role = Role.Tab, onClick = e.onClick)
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(e.icon, null, Modifier.size(24.dp), tint = if (e.selected) HaiColors.Biolicht else HaiColors.Nevel)
                Text(e.label, style = MaterialTheme.typography.labelMedium,
                    color = if (e.selected) HaiColors.Schuim else HaiColors.Nevel,
                    fontWeight = if (e.selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                // Geselecteerd: een stukje waterlijn eronder (niet alleen kleur)
                if (e.selected) Waterline(1f, Modifier.width(22.dp), height = 6.dp, amplitude = 1.dp, wavelength = 11.dp, strokeWidth = 2.dp)
                else Spacer(Modifier.height(6.dp))
            }
        }
    }
}

// --- Rail (TV) ----------------------------------------------------------------------------

val RailCollapsed = 76.dp
private val RailExpanded = 230.dp

/** TV: smalle rail met iconen die uitklapt (met labels) zodra hij focus krijgt. */
@Composable
private fun TvRail(shell: ShellData, items: List<NavEntry>) {
    var expanded by remember { mutableStateOf(false) }
    val reduce = LocalReduceMotion.current
    val width by animateDpAsState(if (expanded) RailExpanded else RailCollapsed, HaiMotion.spatial(reduce), label = "rail")
    // Entering the rail lands on the section you're in (not on whatever item is nearest)
    val requesters = remember(items.size) { List(items.size) { FocusRequester() } }
    val selected = items.indexOfFirst { it.selected }
    Column(
        Modifier.fillMaxHeight().width(width)
            .background(
                if (expanded) Brush.horizontalGradient(listOf(HaiColors.BgBottom, HaiColors.Abyss.copy(alpha = 0.97f)))
                else Brush.horizontalGradient(listOf(HaiColors.BgBottom.copy(alpha = 0.9f), Color.Transparent))
            )
            .onFocusChanged { expanded = it.hasFocus }
            .focusProperties { onEnter = { if (selected >= 0) runCatching { requesters[selected].requestFocus() } } }
            .focusGroup()
            .padding(horizontal = 12.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.padding(start = 6.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(shell.avatarUrl, shell.userName, 40.dp)
            if (expanded) Column(Modifier.padding(start = 12.dp)) {
                Text(shell.userName.ifBlank { "Hai Media" }, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(shell.server?.name.orEmpty(), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1)
            }
        }
        items.forEachIndexed { i, e -> RailItem(e, expanded, requesters[i]) }
    }
}

@Composable
private fun RailItem(e: NavEntry, expanded: Boolean, requester: FocusRequester) {
    val interaction = remember { MutableInteractionSource() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focused by interaction.collectIsFocusedAsState()
    val shape = CircleShape
    Surface(
        // After picking a section, hand focus to the page (the rail closes) instead of staying in the rail
        // (the page may still be loading: keep trying for ~4 s until there is something to focus)
        onClick = {
            e.onClick()
            scope.launch {
                repeat(27) {
                    kotlinx.coroutines.delay(150)
                    if (focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)) return@launch
                }
            }
        }, interactionSource = interaction, shape = shape,
        color = when { focused -> HaiColors.Diep2; e.selected -> HaiColors.Diep; else -> Color.Transparent },
        contentColor = when { focused -> HaiColors.Schuim; e.selected -> HaiColors.Biolicht; else -> HaiColors.Nevel },
        modifier = Modifier.fillMaxWidth().height(52.dp).focusRequester(requester).focusRing(interaction, shape, 1.04f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(e.icon, e.label, Modifier.size(24.dp))
            if (expanded) Text(e.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (e.selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(start = 16.dp))
        }
    }
}
