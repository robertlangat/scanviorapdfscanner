package com.mobitechtechnologies.scanviora.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mobitechtechnologies.scanviora.ui.camera.CameraScreen
import com.mobitechtechnologies.scanviora.ui.crop.CropScreen
import com.mobitechtechnologies.scanviora.ui.export.ExportScreen
import com.mobitechtechnologies.scanviora.ui.home.HomeScreen
import com.mobitechtechnologies.scanviora.ui.ocr.OcrTextScreen
import com.mobitechtechnologies.scanviora.ui.review.ReviewScreen
import com.mobitechtechnologies.scanviora.ui.settings.SettingsScreen
import com.mobitechtechnologies.scanviora.ui.viewer.ViewerScreen

object Routes {
    const val HOME = "home"
    fun camera(docId: Long = -1, retakePageId: Long = -1) = "camera?docId=$docId&retake=$retakePageId"
    fun review(docId: Long) = "review/$docId"
    fun crop(pageId: Long) = "crop/$pageId"
    fun viewer(docId: Long, page: Int = 0) = "viewer/$docId?page=$page"
    fun ocr(docId: Long, page: Int) = "ocr/$docId/$page"
    fun export(docId: Long) = "export/$docId"
    const val SETTINGS = "settings"
}

@Composable
fun ScanvioraNavHost() {
    val nav = rememberNavController()
    val longArg = { name: String -> navArgument(name) { type = NavType.LongType; defaultValue = -1L } }
    NavHost(nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                openCamera = { nav.navigate(Routes.camera()) },
                openReview = { nav.navigate(Routes.review(it)) },
                openViewer = { id, page -> nav.navigate(Routes.viewer(id, page)) },
                openSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable("camera?docId={docId}&retake={retake}", arguments = listOf(longArg("docId"), longArg("retake"))) { e ->
            val docId = e.arguments?.getLong("docId") ?: -1L
            val retake = e.arguments?.getLong("retake") ?: -1L
            CameraScreen(
                existingDocId = docId, retakePageId = retake,
                onDone = { id ->
                    if (docId == -1L && id != null) nav.navigate(Routes.review(id)) { popUpTo(Routes.HOME) } else nav.popBackStack()
                },
                onCancel = { nav.popBackStack() },
            )
        }
        composable("review/{docId}", arguments = listOf(longArg("docId"))) { e ->
            val docId = e.arguments?.getLong("docId") ?: -1L
            ReviewScreen(
                docId = docId,
                addPages = { nav.navigate(Routes.camera(docId)) },
                retake = { pageId -> nav.navigate(Routes.camera(docId, pageId)) },
                editPage = { pageId -> nav.navigate(Routes.crop(pageId)) },
                onSaved = { nav.navigate(Routes.viewer(docId)) { popUpTo(Routes.HOME) } },
                onDiscarded = { nav.popBackStack(Routes.HOME, inclusive = false) },
                onBack = { nav.popBackStack() },
            )
        }
        composable("crop/{pageId}", arguments = listOf(longArg("pageId"))) { e ->
            CropScreen(pageId = e.arguments?.getLong("pageId") ?: -1L, onDone = { nav.popBackStack() })
        }
        composable(
            "viewer/{docId}?page={page}",
            arguments = listOf(longArg("docId"), navArgument("page") { type = NavType.IntType; defaultValue = 0 }),
        ) { e ->
            val docId = e.arguments?.getLong("docId") ?: -1L
            ViewerScreen(
                docId = docId, initialPage = e.arguments?.getInt("page") ?: 0,
                openOcr = { page -> nav.navigate(Routes.ocr(docId, page)) },
                openExport = { nav.navigate(Routes.export(docId)) },
                openReview = { nav.navigate(Routes.review(docId)) },
                editPage = { pageId -> nav.navigate(Routes.crop(pageId)) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            "ocr/{docId}/{page}",
            arguments = listOf(longArg("docId"), navArgument("page") { type = NavType.IntType; defaultValue = 0 }),
        ) { e ->
            OcrTextScreen(docId = e.arguments?.getLong("docId") ?: -1L, pageIndex = e.arguments?.getInt("page") ?: 0, onBack = { nav.popBackStack() })
        }
        composable("export/{docId}", arguments = listOf(longArg("docId"))) { e ->
            ExportScreen(docId = e.arguments?.getLong("docId") ?: -1L, onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
    }
}
