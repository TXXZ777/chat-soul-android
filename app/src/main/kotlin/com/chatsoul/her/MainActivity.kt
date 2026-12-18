package com.chatsoul.her

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.ui.ConfigScreen
import com.chatsoul.her.ui.HomeScreen
import com.chatsoul.her.ui.LocalChatScreen
import com.chatsoul.her.ui.MemoryScreen
import com.chatsoul.her.ui.MindScreen
import com.chatsoul.her.ui.PersonaScreen
import com.chatsoul.her.ui.theme.Theme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var openLocalChatFlag by mutableStateOf(false)

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openLocalChatFlag = intent?.getBooleanExtra("open_local_chat", false) == true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            Theme {
                HerRootApp(
                    initialOpenLocalChat = openLocalChatFlag,
                    onConsumeOpenLocalChat = { openLocalChatFlag = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_local_chat", false)) {
            openLocalChatFlag = true
        }
    }
}

@Composable
private fun HerRootApp(
    initialOpenLocalChat: Boolean,
    onConsumeOpenLocalChat: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var showLocalChat by rememberSaveable { mutableStateOf(initialOpenLocalChat) }

    LaunchedEffect(initialOpenLocalChat) {
        if (initialOpenLocalChat) {
            showLocalChat = true
            onConsumeOpenLocalChat()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> PythonRuntime.setForeground(true)
                Lifecycle.Event.ON_STOP -> PythonRuntime.setForeground(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val showMessage: (String) -> Unit = { msg ->
        if (msg.isNotBlank()) {
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }
    }

    if (showLocalChat) {
        BackHandler { showLocalChat = false }
        LocalChatScreen(
            onBack = { showLocalChat = false },
            onJumpToMind = {
                showLocalChat = false
                currentTab = 1
            },
            onShowMessage = showMessage,
            snackbarHostState = snackbarHostState
        )
        return
    }

    val navItems = listOf(
        Triple("控制台", Icons.Rounded.Home, 0),
        Triple("心声", Icons.Rounded.Psychology, 1),
        Triple("人格", Icons.Rounded.Face, 2),
        Triple("配置", Icons.Rounded.Settings, 3),
        Triple("记忆", Icons.Rounded.Memory, 4)
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                navItems.forEach { (label, icon, idx) ->
                    NavigationBarItem(
                        selected = currentTab == idx,
                        onClick = { currentTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            when (currentTab) {
                0 -> HomeScreen(
                    onOpenLocalChat = { showLocalChat = true },
                    onOpenMind = { currentTab = 1 },
                    onOpenConfig = { currentTab = 3 },
                    onShowMessage = showMessage
                )
                1 -> MindScreen()
                2 -> PersonaScreen(onShowMessage = showMessage)
                3 -> ConfigScreen(onShowMessage = showMessage)
                4 -> MemoryScreen(onShowMessage = showMessage)
            }
        }
    }
}
