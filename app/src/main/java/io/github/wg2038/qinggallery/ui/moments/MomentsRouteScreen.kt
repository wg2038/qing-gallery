package io.github.wg2038.qinggallery.ui.moments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.YearCapsule
import io.github.wg2038.qinggallery.ui.shell.QingMainTopBar

@Composable
fun MomentsRouteScreen(
    viewModel: MomentsViewModel,
    onOpenStory: (MemoryStory) -> Unit,
    onOpenYearCapsule: (YearCapsule) -> Unit,
    onOpenRediscoverMedia: (Long, List<Long>) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(viewModel) {
        viewModel.activate()
        viewModel.onPageEntered()
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            QingMainTopBar(
                title = stringResource(R.string.moments_title),
                titleOrder = 2,
                onSettingsClick = {},
                showSettingsButton = false,
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth(),
            )
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            MomentsScreen(
                state = state,
                onOpenStory = onOpenStory,
                onOpenYearCapsule = onOpenYearCapsule,
                onOpenRediscoverMedia = onOpenRediscoverMedia,
                onScreenResumed = viewModel::onScreenResumed,
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize(),
            )
        }
    }
}
