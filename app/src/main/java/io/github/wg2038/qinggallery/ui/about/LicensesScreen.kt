package io.github.wg2038.qinggallery.ui.about

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.rememberQingBrandEmblemShape
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import io.github.wg2038.qinggallery.ui.settings.SettingsSectionHeader
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedCard
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedGroup
import io.github.wg2038.qinggallery.ui.settings.edgeToEdgeListPadding

internal enum class LicenseCategory {
    APPLICATION,
    FONT,
    LIBRARY,
}

internal data class LicenseAttributionItem(
    val name: String,
    // Null for the application itself: its card is name + SPDX badge only, no subtitle.
    @param:StringRes val descriptionRes: Int?,
    val licenseSpdx: String,
    val category: LicenseCategory,
)

internal object LicenseAttributions {
    val application: List<LicenseAttributionItem> = listOf(
        LicenseAttributionItem(
            name = "Qing Gallery",
            descriptionRes = null,
            licenseSpdx = "MIT",
            category = LicenseCategory.APPLICATION,
        ),
    )

    val fonts: List<LicenseAttributionItem> = listOf(
        LicenseAttributionItem(
            name = "Google Sans Flex",
            descriptionRes = R.string.licenses_desc_font_google_sans_flex,
            licenseSpdx = "SIL OFL 1.1",
            category = LicenseCategory.FONT,
        ),
        LicenseAttributionItem(
            name = "Outfit",
            descriptionRes = R.string.licenses_desc_font_outfit,
            licenseSpdx = "SIL OFL 1.1",
            category = LicenseCategory.FONT,
        ),
    )

    val libraries: List<LicenseAttributionItem> = listOf(
        LicenseAttributionItem(
            name = "Jetpack Compose & Material 3",
            descriptionRes = R.string.licenses_desc_lib_compose,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX Navigation",
            descriptionRes = R.string.licenses_desc_lib_navigation,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX Room",
            descriptionRes = R.string.licenses_desc_lib_room,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX DataStore",
            descriptionRes = R.string.licenses_desc_lib_datastore,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX WorkManager",
            descriptionRes = R.string.licenses_desc_lib_work,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX Biometric",
            descriptionRes = R.string.licenses_desc_lib_biometric,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX ExifInterface",
            descriptionRes = R.string.licenses_desc_lib_exif,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX Graphics Shapes",
            descriptionRes = R.string.licenses_desc_lib_shapes,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX ProfileInstaller",
            descriptionRes = R.string.licenses_desc_lib_profileinstaller,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "Kotlinx Coroutines",
            descriptionRes = R.string.licenses_desc_lib_coroutines,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "AndroidX Media3",
            descriptionRes = R.string.licenses_desc_lib_media3,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "Coil 3",
            descriptionRes = R.string.licenses_desc_lib_coil,
            licenseSpdx = "Apache-2.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "C2PA Trust List",
            descriptionRes = R.string.licenses_desc_c2pa_trust_list,
            licenseSpdx = "CC-BY-4.0",
            category = LicenseCategory.LIBRARY,
        ),
        LicenseAttributionItem(
            name = "MaterialKolor",
            descriptionRes = R.string.licenses_desc_lib_materialkolor,
            licenseSpdx = "MIT",
            category = LicenseCategory.LIBRARY,
        ),
    )

    val all: List<LicenseAttributionItem> = application + fonts + libraries
}

/**
 * Full-screen Edge-to-Edge M3E Open-Source Licenses & Font Attributions route
 * organized into segmented cards with monospaced SPDX license pills.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LargeTopAppBar(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth(),
                    title = {
                        Text(
                            text = stringResource(R.string.about_licenses_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = QingIcons.Back,
                                contentDescription = stringResource(R.string.viewer_back),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
        LazyColumn(
            contentPadding = edgeToEdgeListPadding(innerPadding, top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize(),
        ) {
            item(key = "section_app_license") {
                SettingsSectionHeader(stringResource(R.string.licenses_section_app))
            }

            item(key = "group_app_license") {
                SettingsSegmentedGroup {
                    LicenseAttributions.application.forEach { appItem ->
                        item(key = appItem.name) { shape ->
                            LicenseAttributionRow(
                                item = appItem,
                                shape = shape,
                                showBrandEmblem = true,
                                onClick = { openUrlExternal(context, QingRepoConfig.LICENSE_URL) },
                            )
                        }
                    }
                    item(key = "view_full_license") { shape ->
                        AboutSegmentedActionRow(
                            shape = shape,
                            icon = QingIcons.OpenInNew,
                            title = stringResource(R.string.licenses_view_full_license),
                            onClick = { openUrlExternal(context, QingRepoConfig.LICENSE_URL) },
                        )
                    }
                }
            }

            item(key = "section_fonts") {
                SettingsSectionHeader(stringResource(R.string.licenses_section_fonts))
            }

            item(key = "group_fonts") {
                SettingsSegmentedGroup {
                    LicenseAttributions.fonts.forEach { fontItem ->
                        item(key = fontItem.name) { shape ->
                            LicenseAttributionRow(
                                item = fontItem,
                                shape = shape,
                            )
                        }
                    }
                }
            }

            item(key = "section_libraries") {
                SettingsSectionHeader(stringResource(R.string.licenses_section_libraries))
            }

            item(key = "group_libraries") {
                SettingsSegmentedGroup {
                    LicenseAttributions.libraries.forEach { libItem ->
                        item(key = libItem.name) { shape ->
                            LicenseAttributionRow(
                                item = libItem,
                                shape = shape,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun LicenseAttributionRow(
    item: LicenseAttributionItem,
    shape: RoundedCornerShape,
    showBrandEmblem: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    SettingsSegmentedCard(shape = shape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 68.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBrandEmblem) {
                val emblemShape = rememberQingBrandEmblemShape()
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = emblemShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = QingIcons.brandMarkPainter(),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                // SPDX badge rides the title line's right edge; the one-line note below owns the
                // full row width, so neither wraps at large font scales.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    LicenseBadgePill(licenseSpdx = item.licenseSpdx)
                }
                val descriptionRes = item.descriptionRes
                if (descriptionRes != null) {
                    Text(
                        text = stringResource(descriptionRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LicenseBadgePill(
    licenseSpdx: String,
) {
    val (containerColor, contentColor) = when (licenseSpdx) {
        "MIT" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "SIL OFL 1.1" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = QingShapeTokens.Pill,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = licenseSpdx,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}
