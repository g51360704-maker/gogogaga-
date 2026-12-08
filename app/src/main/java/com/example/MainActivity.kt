package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auth.signOutUser
import com.example.data.model.UiState
import com.example.data.model.UserRole
import com.example.data.repository.ClipVibeRepository
import com.example.ui.navigation.AppRoutes
import com.example.ui.navigation.RoleGuard
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BannedAccountScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.UploadScreen
import com.example.ui.theme.ClipVibeTheme
import com.example.ui.viewmodel.AdminViewModel
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClipVibeTheme {
                AppNavigationRoot()
            }
        }
    }
}

@Composable
fun AppNavigationRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        key(user.uid) {
            ClipVibeSessionHost(
                currentUserId = user.uid,
                firebaseUser = user
            )
        }
    }
}

@Composable
private fun ClipVibeSessionHost(
    currentUserId: String,
    firebaseUser: FirebaseUser
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val mainViewModel: MainViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                MainViewModel(ClipVibeRepository(db), currentUserId)
            }
        }
    )

    LaunchedEffect(currentUserId) {
        mainViewModel.bootstrapUser(firebaseUser)
    }

    val userState by mainViewModel.currentUserState.collectAsStateWithLifecycle()
    val feedState by mainViewModel.feedVideosState.collectAsStateWithLifecycle()
    val likedVideoIds by mainViewModel.likedVideoIds.collectAsStateWithLifecycle()
    val savedVideoIds by mainViewModel.savedVideoIds.collectAsStateWithLifecycle()
    val commentsState by mainViewModel.commentsState.collectAsStateWithLifecycle()
    val selectedVideoForComments by mainViewModel.selectedVideoForComments.collectAsStateWithLifecycle()

    val currentAccount = (userState as? UiState.Success)?.data
    if (currentAccount != null && currentAccount.hasBannedStatus()) {
        BannedAccountScreen(
            displayName = currentAccount.displayName,
            onSignOut = {
                signOutUser(credentialManager, scope)
            }
        )
        return
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(mainViewModel) {
        mainViewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    var selectedFeedVideoId by remember { mutableStateOf<String?>(null) }

    val isAdmin = currentAccount?.hasAdminRole() == true

    data class NavTab(
        val route: String,
        val label: String,
        val selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
        val unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
        val tag: String
    )

    val navTabs = remember(isAdmin) {
        buildList {
            add(NavTab(AppRoutes.FEED, "Feed", Icons.Filled.Home, Icons.Outlined.Home, "nav_feed"))
            add(NavTab(AppRoutes.UPLOAD, "Upload", Icons.Filled.AddCircle, Icons.Outlined.AddCircleOutline, "nav_upload"))
            add(NavTab(AppRoutes.PROFILE, "Profile", Icons.Filled.Person, Icons.Outlined.Person, "nav_profile"))
            if (isAdmin) {
                add(NavTab(AppRoutes.ADMIN, "Admin", Icons.Filled.AdminPanelSettings, Icons.Outlined.AdminPanelSettings, "nav_admin"))
            }
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        navTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppRoutes.FEED,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    composable(AppRoutes.FEED) {
                        FeedScreen(
                            feedState = feedState,
                            likedVideoIds = likedVideoIds,
                            savedVideoIds = savedVideoIds,
                            commentsState = commentsState,
                            selectedVideoForComments = selectedVideoForComments,
                            initialVideoId = selectedFeedVideoId,
                            onToggleLike = mainViewModel::toggleLike,
                            onToggleSave = mainViewModel::toggleSave,
                            onOpenComments = mainViewModel::openComments,
                            onPostComment = mainViewModel::postComment,
                            onNavigateToUpload = { navigateToTab(AppRoutes.UPLOAD) }
                        )
                    }

                    composable(AppRoutes.UPLOAD) {
                        UploadScreen(
                            onPublishVideo = mainViewModel::publishVideo,
                            onUploadSuccessNavigateToFeed = {
                                selectedFeedVideoId = null
                                navigateToTab(AppRoutes.FEED)
                            }
                        )
                    }

                    composable(AppRoutes.PROFILE) {
                        ProfileScreen(
                            userState = userState,
                            feedState = feedState,
                            savedVideoIds = savedVideoIds,
                            onUpdateProfile = mainViewModel::updateProfile,
                            onDeleteOwnVideo = mainViewModel::deleteOwnVideo,
                            onOpenVideoInFeed = { videoId ->
                                selectedFeedVideoId = videoId
                                navigateToTab(AppRoutes.FEED)
                            },
                            onOpenAdminDashboard = {
                                navigateToTab(AppRoutes.ADMIN)
                            },
                            onSignOut = {
                                signOutUser(credentialManager, scope)
                            }
                        )
                    }

                    // RBAC-Protected Admin Route Middleware
                    composable(AppRoutes.ADMIN) {
                        RoleGuard(
                            requiredRole = UserRole.ADMIN,
                            userState = userState,
                            onAccessDeniedRedirect = { navigateToTab(AppRoutes.FEED) }
                        ) { adminAccount ->
                            val adminViewModel: AdminViewModel = viewModel(
                                key = "admin_${adminAccount.userId}",
                                factory = viewModelFactory {
                                    initializer {
                                        val app = checkNotNull(this[APPLICATION_KEY])
                                        val databaseId = app.getString(R.string.firestore_database_id)
                                        val db = FirebaseFirestore.getInstance(databaseId)
                                        AdminViewModel(ClipVibeRepository(db), adminAccount.userId)
                                    }
                                }
                            )

                            LaunchedEffect(adminViewModel) {
                                adminViewModel.events.collect { msg ->
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }

                            val stats by adminViewModel.statsState.collectAsStateWithLifecycle()
                            val usersState by adminViewModel.allUsersState.collectAsStateWithLifecycle()
                            val videosState by adminViewModel.allVideosState.collectAsStateWithLifecycle()

                            AdminDashboardScreen(
                                currentAdminId = adminAccount.userId,
                                stats = stats,
                                usersState = usersState,
                                videosState = videosState,
                                onToggleUserBan = adminViewModel::toggleUserBan,
                                onToggleVideoModeration = adminViewModel::toggleVideoModeration,
                                onDeleteVideoPermanently = adminViewModel::deleteVideoPermanently,
                                onBack = { navigateToTab(AppRoutes.PROFILE) }
                            )
                        }
                    }
                }
            }
        }
    }
}
