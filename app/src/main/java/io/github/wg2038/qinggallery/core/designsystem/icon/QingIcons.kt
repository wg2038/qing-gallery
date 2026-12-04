package io.github.wg2038.qinggallery.core.designsystem.icon

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import io.github.wg2038.qinggallery.R

/**
 * Centralized rounded symbol icon registry for Qing Gallery.
 */
object QingIcons {
    val Photos: ImageVector get() = Icons.Rounded.Photo
    val PhotosLibrary: ImageVector get() = Icons.Rounded.PhotoLibrary
    val Collections: ImageVector get() = Icons.Rounded.Collections
    val Search: ImageVector get() = Icons.Rounded.Search
    val Settings: ImageVector get() = Icons.Rounded.Settings
    val Palette: ImageVector get() = Icons.Rounded.Palette
    val AddPhoto: ImageVector get() = Icons.Rounded.AddPhotoAlternate
    val Shield: ImageVector get() = Icons.Rounded.Security
    val Verified: ImageVector get() = Icons.Rounded.VerifiedUser
    val Sparkle: ImageVector get() = Icons.Rounded.AutoAwesome
    val Check: ImageVector get() = Icons.Rounded.Check
    val ThemeAuto: ImageVector get() = Icons.Rounded.BrightnessAuto
    val ThemeDark: ImageVector get() = Icons.Rounded.DarkMode
    val ThemeLight: ImageVector get() = Icons.Rounded.LightMode
    val Amoled: ImageVector get() = Icons.Rounded.Contrast

    @Composable
    fun brandMarkPainter(): Painter = painterResource(id = R.drawable.ic_qing_mark)
}
