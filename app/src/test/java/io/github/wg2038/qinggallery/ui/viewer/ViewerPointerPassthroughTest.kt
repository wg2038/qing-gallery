package io.github.wg2038.qinggallery.ui.viewer

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xxhdpi")
class ViewerPointerPassthroughTest {

    @Test
    fun `closing overlay pager lets taps reach the clickable layer underneath`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var underlayClicks = 0
        var interruptions = 0
        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable { underlayClicks++ },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .sharePointerInputWithSiblings(onPointerDown = { interruptions++ }),
                        ) {
                            val pagerState = rememberPagerState(pageCount = { 1 })
                            HorizontalPager(
                                state = pagerState,
                                userScrollEnabled = false,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1080, 2400)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))

            val downTime = SystemClock.uptimeMillis()
            val x = 540f
            val y = 1200f
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
            decor.dispatchTouchEvent(down)
            down.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(30))
            val up = MotionEvent.obtain(downTime, downTime + 50L, MotionEvent.ACTION_UP, x, y, 0)
            decor.dispatchTouchEvent(up)
            up.recycle()
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(150))

            assertEquals(1, underlayClicks)
            assertEquals(1, interruptions)
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `closing overlay hides on down and removes on up without cancelling grid scroll`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var scrollValue = 0
        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val scrollState = rememberScrollState()
                        LaunchedEffect(scrollState) {
                            snapshotFlow { scrollState.value }.collect { scrollValue = it }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .height(4000.dp),
                            )
                        }

                        var overlayVisible by remember { mutableStateOf(true) }
                        var interrupted by remember { mutableStateOf(false) }
                        if (overlayVisible) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (interrupted) Modifier.graphicsLayer { alpha = 0f } else Modifier)
                                    .sharePointerInputWithSiblings(
                                        onPointerDown = { interrupted = true },
                                        onPointerUp = {
                                            if (interrupted) overlayVisible = false
                                        },
                                    ),
                            ) {
                                val pagerState = rememberPagerState(pageCount = { 1 })
                                HorizontalPager(
                                    state = pagerState,
                                    userScrollEnabled = false,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Box(modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1080, 2400)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(100))

            val base = SystemClock.uptimeMillis()
            val x = 540f
            fun send(action: Int, y: Float, dt: Long) {
                val event = MotionEvent.obtain(base, base + dt, action, x, y, 0)
                decor.dispatchTouchEvent(event)
                event.recycle()
                shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            }
            send(MotionEvent.ACTION_DOWN, 1800f, 0)
            send(MotionEvent.ACTION_MOVE, 1650f, 16)
            send(MotionEvent.ACTION_MOVE, 1400f, 32)
            send(MotionEvent.ACTION_MOVE, 1100f, 48)
            send(MotionEvent.ACTION_UP, 1100f, 64)
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(300))

            assertTrue("grid scroll did not advance: $scrollValue", scrollValue > 0)
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
