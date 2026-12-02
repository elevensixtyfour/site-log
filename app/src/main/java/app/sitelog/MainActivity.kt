package app.sitelog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb

sealed interface Screen {
    data object Home : Screen
    data class SiteView(val ref: String, val autoCamera: Boolean = false) : Screen
    data class Camera(val ref: String) : Screen
    data class PhotoView(val ref: String, val index: Int) : Screen
    data object Settings : Screen
    data object Visits : Screen
    data class PortalView(val ref: String, val id: String? = null) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Diag.init(this)
        Repo.init(this)
        Applications.init(this)
        Diag.log("APP", "opened ${BuildConfig.VERSION_NAME}")
        setContent {
            val dark by Store.darkMode.collectAsState()
            val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
            val top = stack.last()
            val inCamera = top is Screen.Camera || top is Screen.PhotoView
            LaunchedEffect(dark, inCamera) {
                val light = !dark && !inCamera
                val bars = if (light) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            LaunchedEffect(Unit) { Updater.autoCheck(this@MainActivity) }

            fun push(s: Screen) { stack.add(s) }
            fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
            BackHandler(stack.size > 1) { pop() }

            SiteTheme {
                Box(Modifier.fillMaxSize().background(Ink.Paper)) {
                    when (top) {
                        Screen.Home -> HomeTabs(
                            openSite = { push(Screen.SiteView(it)) },
                            openCamera = { push(Screen.SiteView(it, autoCamera = true)) },
                            openSettings = { push(Screen.Settings) },
                            openVisits = { push(Screen.Visits) },
                            openPortal = { ref, id -> push(Screen.PortalView(ref, id)) },
                        )
                        is Screen.SiteView -> SiteScreen(
                            top.ref, ::pop,
                            autoCamera = top.autoCamera,
                            onAutoCameraUsed = { stack[stack.lastIndex] = top.copy(autoCamera = false) },
                            openCamera = { push(Screen.Camera(top.ref)) },
                            openPhoto = { push(Screen.PhotoView(top.ref, it)) },
                            openPortal = { push(Screen.PortalView(top.ref)) },
                            onRenamed = { stack[stack.lastIndex] = Screen.SiteView(it) },
                        )
                        is Screen.Camera -> CameraScreen(top.ref, ::pop)
                        is Screen.PhotoView -> PhotoScreen(top.ref, top.index, ::pop)
                        Screen.Settings -> SettingsScreen(::pop)
                        Screen.Visits -> CalendarScreen(::pop, openSite = { push(Screen.SiteView(it)) })
                        is Screen.PortalView -> PortalScreen(top.ref, top.id, ::pop)
                    }
                }
            }
        }
    }
}
