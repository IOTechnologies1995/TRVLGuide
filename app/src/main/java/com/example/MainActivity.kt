package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auth.attemptAutoSignIn
import com.example.auth.signOutUser
import com.example.data.ItineraryRepository
import com.example.data.LocationHelper
import com.example.data.PlacesRepository
import com.example.ui.TrvlGuideViewModel
import com.example.ui.UiState
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ExploreScreen
import com.example.ui.screens.ItineraryScreen
import com.example.ui.theme.TRVLGuideTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

const val ROUTE_EXPLORE = "explore"
const val ROUTE_ITINERARY = "itinerary"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TRVLGuideTheme {
                AppNavigation()
            }
        }
    }
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            TrvlGuideMainScaffold(
                currentUserId = user.uid,
                userEmail = user.email.orEmpty(),
                userDisplayName = user.displayName.orEmpty(),
                onSignOut = {
                    signOutUser(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrvlGuideMainScaffold(
    currentUserId: String,
    userEmail: String,
    userDisplayName: String,
    onSignOut: () -> Unit
) {
    val viewModel: TrvlGuideViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val locationHelper = LocationHelper(app)
                val placesRepo = PlacesRepository(locationHelper = locationHelper)
                val itineraryRepo = ItineraryRepository(db = db)
                TrvlGuideViewModel(
                    placesRepository = placesRepo,
                    itineraryRepository = itineraryRepo,
                    currentUserId = currentUserId
                )
            }
        }
    )

    val exploreState by viewModel.exploreState.collectAsStateWithLifecycle()
    val itineraryState by viewModel.itineraryState.collectAsStateWithLifecycle()
    val savedStops = remember(itineraryState) {
        (itineraryState as? UiState.Success)?.data.orEmpty()
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_EXPLORE
    val snackbarHostState = remember { SnackbarHostState() }
    var showAccountDialog by remember { mutableStateOf(false) }

    LaunchedEffect(exploreState.statusMessage) {
        val msg = exploreState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = { showAccountDialog = true },
                            modifier = Modifier.testTag("account_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = stringResource(R.string.cd_account),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_EXPLORE,
                            onClick = { navigateTo(ROUTE_EXPLORE) },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ROUTE_EXPLORE) {
                                        Icons.Rounded.Explore
                                    } else {
                                        Icons.Outlined.Explore
                                    },
                                    contentDescription = stringResource(R.string.nav_explore)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_explore)) },
                            modifier = Modifier.testTag("nav_explore_tab")
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_ITINERARY,
                            onClick = { navigateTo(ROUTE_ITINERARY) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (savedStops.isNotEmpty()) {
                                            Badge { Text("${savedStops.size}") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (currentRoute == ROUTE_ITINERARY) {
                                            Icons.Rounded.Bookmark
                                        } else {
                                            Icons.Rounded.BookmarkBorder
                                        },
                                        contentDescription = stringResource(R.string.nav_itinerary)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_itinerary)) },
                            modifier = Modifier.testTag("nav_itinerary_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        NavigationRailItem(
                            selected = currentRoute == ROUTE_EXPLORE,
                            onClick = { navigateTo(ROUTE_EXPLORE) },
                            icon = {
                                Icon(
                                    imageVector = if (currentRoute == ROUTE_EXPLORE) {
                                        Icons.Rounded.Explore
                                    } else {
                                        Icons.Outlined.Explore
                                    },
                                    contentDescription = stringResource(R.string.nav_explore)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_explore)) },
                            modifier = Modifier.testTag("rail_explore_tab")
                        )
                        NavigationRailItem(
                            selected = currentRoute == ROUTE_ITINERARY,
                            onClick = { navigateTo(ROUTE_ITINERARY) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (savedStops.isNotEmpty()) {
                                            Badge { Text("${savedStops.size}") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (currentRoute == ROUTE_ITINERARY) {
                                            Icons.Rounded.Bookmark
                                        } else {
                                            Icons.Rounded.BookmarkBorder
                                        },
                                        contentDescription = stringResource(R.string.nav_itinerary)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_itinerary)) },
                            modifier = Modifier.testTag("rail_itinerary_tab")
                        )
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_EXPLORE,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_EXPLORE) {
                        ExploreScreen(
                            exploreState = exploreState,
                            savedStops = savedStops,
                            onZipInputChange = viewModel::onZipInputChange,
                            onSearchZip = viewModel::searchByZipCode,
                            onSearchGps = viewModel::searchByGps,
                            onRadiusSelected = viewModel::onRadiusSelected,
                            onCategorySelected = viewModel::onCategorySelected,
                            onKeywordFilterChange = viewModel::onKeywordFilterChange,
                            onToggleSavePlace = viewModel::togglePlaceSaved,
                            onSavePlaceWithDetails = viewModel::savePlaceWithDetails,
                            onRemoveStop = viewModel::removeStop
                        )
                    }
                    composable(ROUTE_ITINERARY) {
                        ItineraryScreen(
                            itineraryState = itineraryState,
                            onToggleVisited = viewModel::toggleStopVisited,
                            onUpdateStopDetails = viewModel::updateStopDetails,
                            onRemoveStop = viewModel::removeStop,
                            onNavigateToExplore = { navigateTo(ROUTE_EXPLORE) }
                        )
                    }
                }
            }
        }
    }

    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            title = { Text("Traveler Account") },
            text = {
                Column {
                    if (userDisplayName.isNotBlank()) {
                        Text(
                            text = userDisplayName,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    if (userEmail.isNotBlank()) {
                        Text(
                            text = userEmail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccountDialog = false
                        onSignOut()
                    },
                    modifier = Modifier.testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("  ${stringResource(R.string.sign_out)}")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}
