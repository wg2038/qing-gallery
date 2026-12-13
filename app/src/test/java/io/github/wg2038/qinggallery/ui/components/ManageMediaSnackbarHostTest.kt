package io.github.wg2038.qinggallery.ui.components

import android.app.Application
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xxhdpi")
class ManageMediaSnackbarHostTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun pumpFrames(activity: ComponentActivity, decor: View, count: Int) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        val scratchCanvas = Canvas()
        repeat(count) {
            shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(16))
            if (decor.isLayoutRequested) {
                decor.measure(widthSpec, heightSpec)
                decor.layout(0, 0, 1200, 2400)
            }
            decor.draw(scratchCanvas)
        }
    }

    private fun ComposeView.findSnackbarBottomPx(message: String): Float? {
        val root = getChildAt(0) as? RootForTest ?: return null
        val node = root.semanticsOwner.getAllSemanticsNodes(false).firstOrNull { candidate ->
            candidate.config.getOrNull(SemanticsProperties.Text)?.any { it.text == message } == true
        } ?: return null
        val bottom = node.boundsInRoot.bottom
        return bottom.takeIf { it > 0f }
    }

    @Test
    fun `exiting bottom clearance simultaneously with snackbar presentation mounts at final position without dropping`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        try {
            var clearance by mutableStateOf(88.dp)
            val snackbarHostState = SnackbarHostState()
            lateinit var scope: CoroutineScope

            val composeView = ComposeView(activity).apply {
                setContent {
                    scope = rememberCoroutineScope()
                    QingGalleryTheme {
                        Box(modifier = Modifier.fillMaxSize()) {
                            QingM3eSnackbarHost(
                                hostState = snackbarHostState,
                                bottomClearance = clearance,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1200, 2400)
            pumpFrames(activity, decor, 12)

            // Simulate Trash completing: selection bar closes (88dp -> 0dp) as Undo snackbar shows.
            clearance = 0.dp
            scope.launch {
                snackbarHostState.showSnackbar(message = "Moved to trash", actionLabel = "Undo")
            }

            val observedBottoms = mutableListOf<Float>()
            repeat(12) {
                pumpFrames(activity, decor, 1)
                composeView.findSnackbarBottomPx("Moved to trash")?.let { observedBottoms += it }
            }
            pumpFrames(activity, decor, 25)
            val settledBottom = composeView.findSnackbarBottomPx("Moved to trash")

            assertTrue("Snackbar text node should mount with real bounds during early frames", observedBottoms.isNotEmpty())
            assertNotNull("Settled snackbar should still be visible", settledBottom)
            assertTrue("Settled snackbar should sit near bottom of 2400px viewport, was $settledBottom", settledBottom!! > 2000f)
            // At xxhdpi, 88.dp = 264px. If the old clearance leaked into frame 1, the first
            // observed bottom would sit ~264px higher (smaller Y) and then drop to settledBottom.
            assertTrue(
                "First visible bottom (${observedBottoms.first()}) should already match settled bottom ($settledBottom)",
                abs(observedBottoms.first() - settledBottom) <= 12f,
            )
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `changing bottom clearance while snackbar stays visible lifts it to match clearance`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        try {
            var clearance by mutableStateOf(0.dp)
            val snackbarHostState = SnackbarHostState()
            lateinit var scope: CoroutineScope

            val composeView = ComposeView(activity).apply {
                setContent {
                    scope = rememberCoroutineScope()
                    QingGalleryTheme {
                        Box(modifier = Modifier.fillMaxSize()) {
                            QingM3eSnackbarHost(
                                hostState = snackbarHostState,
                                bottomClearance = clearance,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
            activity.setContentView(composeView)
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1200, 2400)
            pumpFrames(activity, decor, 12)

            scope.launch {
                snackbarHostState.showSnackbar(message = "Moved to trash", actionLabel = "Undo")
            }
            pumpFrames(activity, decor, 20)
            val baselineBottom = composeView.findSnackbarBottomPx("Moved to trash")
            assertNotNull("Baseline snackbar should be visible with non-zero bounds", baselineBottom)
            assertTrue("Baseline snackbar should sit near bottom of 2400px viewport, was $baselineBottom", baselineBottom!! > 2000f)

            clearance = 88.dp
            pumpFrames(activity, decor, 45)
            val liftedBottom = composeView.findSnackbarBottomPx("Moved to trash")
            assertNotNull("Lifted snackbar should still be visible", liftedBottom)
            val expectedDeltaPx = 88f * activity.resources.displayMetrics.density
            val actualLiftPx = baselineBottom - liftedBottom!!
            assertTrue(
                "Snackbar should lift by ~${expectedDeltaPx}px, actual lift=${actualLiftPx}px (from $baselineBottom to $liftedBottom)",
                abs(actualLiftPx - expectedDeltaPx) <= 8f,
            )
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }
}
