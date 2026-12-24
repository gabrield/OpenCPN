package org.opencpn.compose.ui

import android.opengl.GLSurfaceView
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.opencpn.compose.model.ViewportState
import org.opencpn.compose.nativebridge.OpenCpnNative
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos

/**
 * Full-bleed OpenGL ES 2.0 chart canvas backed by libopencpn_core.so.
 */
@Composable
fun ChartSurfaceView(
    viewport: ViewportState,
    onPan: (deltaLatDeg: Double, deltaLonDeg: Double) -> Unit,
    onZoom: (factor: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestViewport = rememberUpdatedState(viewport)

    val glView = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(
                object : GLSurfaceView.Renderer {
                    private var widthPx = 1
                    private var heightPx = 1

                    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                        OpenCpnNative.onSurfaceCreated()
                    }

                    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                        widthPx = width.coerceAtLeast(1)
                        heightPx = height.coerceAtLeast(1)
                    }

                    override fun onDrawFrame(gl: GL10?) {
                        val vp = latestViewport.value
                        OpenCpnNative.onSurfaceDraw(
                            width = widthPx,
                            height = heightPx,
                            lat = vp.centerLatDeg,
                            lon = vp.centerLonDeg,
                            zoom = vp.zoomScale,
                        )
                    }
                },
            )
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner, glView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    // TODO(maintainer): Coordinate EGL context resume and chart tile cache rebind.
                    glView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    // TODO(maintainer): Coordinate EGL context pause & release transient GPU buffers.
                    glView.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = { glView },
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (zoom != 1f && zoom.isFinite()) {
                        onZoom(zoom.toDouble())
                    }
                    if (pan.x != 0f || pan.y != 0f) {
                        val vp = latestViewport.value
                        val degPerPx = (vp.zoomScale / 3780.0) / 111_320.0
                        val cosLat = cos(Math.toRadians(vp.centerLatDeg)).coerceAtLeast(0.15)
                        val dLat = pan.y * degPerPx
                        val dLon = (-pan.x * degPerPx) / cosLat
                        onPan(dLat, dLon)
                    }
                }
            },
    )
}
