package com.personal.omnistore.ui

import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import coil.compose.AsyncImage

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Full screen pictures: tap hides the controls, pinch or double tap zooms, drag pans, swipe changes. */
@Composable
fun ImageViewer(urls: List<String>, start: Int, message: String?, viewModel: MainViewModel, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { urls.size }
    var controls by rememberSaveable { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    SystemBars(visible = controls)

    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        Box {
            HorizontalPager(state = pager, userScrollEnabled = !zoomed, modifier = Modifier.fillMaxSize()) { page ->
                ZoomableImage(
                    url = urls[page],
                    active = page == pager.currentPage,
                    onTap = { controls = !controls },
                    onZoomed = { zoomed = it },
                )
            }
            if (controls) {
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).safeDrawingPadding()
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onClose) { Text("Close", color = Color.White) }
                    Text("${pager.currentPage + 1} / ${urls.size}")
                    TextButton(onClick = { viewModel.saveImage(urls[pager.currentPage]) }) {
                        Text("Download", color = Color.White)
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) { MessageBar(message, viewModel) }
            }
        }
    }
}

@Composable
private fun ZoomableImage(url: String, active: Boolean, onTap: () -> Unit, onZoomed: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun transform(newScale: Float, pan: Offset) {
        scale = newScale.coerceIn(1f, MAX_ZOOM)
        val limitX = size.width * (scale - 1f) / 2f
        val limitY = size.height * (scale - 1f) / 2f
        offset = if (scale == 1f) {
            Offset.Zero
        } else {
            Offset((offset.x + pan.x).coerceIn(-limitX, limitX), (offset.y + pan.y).coerceIn(-limitY, limitY))
        }
        onZoomed(scale > 1f)
    }

    LaunchedEffect(active) {
        if (!active) {
            scale = 1f
            offset = Offset.Zero
        } else {
            onZoomed(scale > 1f)
        }
    }

    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(url) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { transform(if (scale > 1f) 1f else DOUBLE_TAP_ZOOM, Offset.Zero) },
                )
            }
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // A single finger on an unzoomed picture is left for swiping between pictures.
                        if (event.changes.size > 1 || scale > 1f) {
                            transform(scale * event.calculateZoom(), event.calculatePan())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

/** Hides the status and navigation bars along with the controls (Android 11 and newer). */
@Composable
private fun SystemBars(visible: Boolean) {
    val view = LocalView.current
    DisposableEffect(visible) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = view.windowInsetsController
            controller?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (visible) controller?.show(WindowInsets.Type.systemBars()) else controller?.hide(WindowInsets.Type.systemBars())
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.windowInsetsController?.show(WindowInsets.Type.systemBars())
            }
        }
    }
}
