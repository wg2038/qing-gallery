package io.github.wg2038.qinggallery.core.designsystem.icon

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropLandscape
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Rectangle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import io.github.wg2038.qinggallery.R

/**
 * Centralized rounded symbol icon registry for Qing Gallery.
 */
object QingIcons {
    val Back: ImageVector get() = Icons.AutoMirrored.Rounded.ArrowBack
    val Photos: ImageVector get() = Icons.Rounded.Photo
    val PhotosLibrary: ImageVector get() = Icons.Rounded.PhotoLibrary
    val Search: ImageVector get() = Icons.Rounded.Search
    val Moments: ImageVector get() = Icons.Rounded.AutoAwesomeMotion
    val Settings: ImageVector get() = Icons.Rounded.Settings
    val Palette: ImageVector get() = Icons.Rounded.Palette
    val AddPhoto: ImageVector get() = Icons.Rounded.AddPhotoAlternate
    val Shield: ImageVector get() = Icons.Rounded.Security
    val Verified: ImageVector get() = Icons.Rounded.VerifiedUser
    val Sparkle: ImageVector get() = Icons.Rounded.AutoAwesome
    val Check: ImageVector get() = Icons.Rounded.Check
    val CheckCircle: ImageVector get() = Icons.Rounded.CheckCircle
    val UncheckedCircle: ImageVector get() = Icons.Rounded.RadioButtonUnchecked
    val Close: ImageVector get() = Icons.Rounded.Close
    val SelectAll: ImageVector get() = Icons.Rounded.DoneAll
    val GridView: ImageVector get() = Icons.Rounded.GridView
    val Share: ImageVector get() = Icons.Rounded.Share
    val Favorite: ImageVector get() = Icons.Rounded.Favorite
    val FavoriteBorder: ImageVector get() = Icons.Rounded.FavoriteBorder
    val Delete: ImageVector get() = Icons.Rounded.Delete
    val DeleteForever: ImageVector get() = Icons.Rounded.DeleteForever
    val Restore: ImageVector get() = Icons.Rounded.RestoreFromTrash
    val Play: ImageVector get() = Icons.Rounded.PlayArrow
    val Pause: ImageVector get() = Icons.Rounded.Pause
    val VolumeUp: ImageVector get() = Icons.AutoMirrored.Rounded.VolumeUp
    val VolumeOff: ImageVector get() = Icons.AutoMirrored.Rounded.VolumeOff
    val Speed: ImageVector get() = Icons.Rounded.Speed
    val Copy: ImageVector get() = Icons.Rounded.ContentCopy
    val Wallpaper: ImageVector get() = Icons.Rounded.Wallpaper
    val Location: ImageVector get() = Icons.Rounded.LocationOn
    val Camera: ImageVector get() = Icons.Rounded.CameraAlt
    // Material's Camera icon draws a six-blade aperture, contrasting with CameraAlt's body glyph.
    val Lens: ImageVector get() = Icons.Rounded.Camera
    val Folder: ImageVector get() = Icons.Rounded.FolderOpen
    val VideoCam: ImageVector get() = Icons.Rounded.Videocam
    val AspectRatio: ImageVector get() = Icons.Rounded.AspectRatio
    val Screenshot: ImageVector get() = Icons.Rounded.Screenshot
    val Gif: ImageVector get() = Icons.Rounded.GifBox
    val History: ImageVector get() = Icons.Rounded.History
    val Pin: ImageVector get() = Icons.Rounded.PushPin
    val VisibilityOff: ImageVector get() = Icons.Rounded.VisibilityOff
    val Visibility: ImageVector get() = Icons.Rounded.Visibility
    val MoreVert: ImageVector get() = Icons.Rounded.MoreVert
    val Refresh: ImageVector get() = Icons.Rounded.Refresh
    val DragHandleVertical: ImageVector get() = Icons.Rounded.UnfoldMore
    val ThemeAuto: ImageVector get() = Icons.Rounded.BrightnessAuto
    val Amoled: ImageVector get() = Icons.Rounded.Contrast
    val Album: ImageVector get() = Icons.Rounded.PhotoAlbum
    val MotionPhoto: ImageVector get() = Icons.Rounded.MotionPhotosOn
    val Lock: ImageVector get() = Icons.Rounded.Lock
    val Download: ImageVector get() = Icons.Rounded.Download
    val Restart: ImageVector get() = Icons.Rounded.RestartAlt
    val Warning: ImageVector get() = Icons.Rounded.WarningAmber
    val Fingerprint: ImageVector get() = Icons.Rounded.Fingerprint
    val Backspace: ImageVector get() = Icons.AutoMirrored.Rounded.Backspace
    val Key: ImageVector get() = Icons.Rounded.Key
    val Globe: ImageVector get() = Icons.Rounded.Public
    val Crop: ImageVector get() = Icons.Rounded.Crop
    val CropPortrait: ImageVector get() = Icons.Rounded.CropPortrait
    val CropLandscape: ImageVector get() = Icons.Rounded.CropLandscape
    val RotateRight: ImageVector get() = Icons.Rounded.Rotate90DegreesCw
    val Flip: ImageVector get() = Icons.Rounded.Flip
    val Tune: ImageVector get() = Icons.Rounded.Tune
    val Filter: ImageVector get() = Icons.Rounded.PhotoFilter
    val Brush: ImageVector get() = Icons.Rounded.Brush
    val Highlighter: ImageVector get() = Icons.Rounded.Highlight
    val RectShape: ImageVector get() = Icons.Rounded.Rectangle
    val ArrowShape: ImageVector get() = Icons.AutoMirrored.Rounded.ArrowForward
    val MosaicBlur: ImageVector get() = Icons.Rounded.BlurOn
    val Undo: ImageVector get() = Icons.AutoMirrored.Rounded.Undo
    val Redo: ImageVector get() = Icons.AutoMirrored.Rounded.Redo
    val Compare: ImageVector get() = Icons.Rounded.Compare
    val ExpandLess: ImageVector get() = Icons.Rounded.ExpandLess
    val ExpandMore: ImageVector get() = Icons.Rounded.ExpandMore
    val Save: ImageVector get() = Icons.Rounded.Save
    val Trim: ImageVector get() = Icons.Rounded.ContentCut
    val CaptureFrame: ImageVector get() = Icons.Rounded.PhotoCamera
    val Person: ImageVector get() = Icons.Rounded.Person
    val FontText: ImageVector get() = Icons.Rounded.TextFields
    val OpenInNew: ImageVector get() = Icons.AutoMirrored.Rounded.OpenInNew
    val Code: ImageVector get() = Icons.Rounded.Code
    val Commit: ImageVector get() = Icons.Rounded.Commit
    val Update: ImageVector get() = Icons.Rounded.Update
    val SystemUpdate: ImageVector get() = Icons.Rounded.SystemUpdate
    val NewReleases: ImageVector get() = Icons.Rounded.NewReleases

    @Composable
    fun brandMarkPainter(): Painter = painterResource(id = R.drawable.ic_qing_mark)

    @Composable
    fun githubPainter(): Painter = painterResource(id = R.drawable.ic_github)

    @Composable
    fun xSocialPainter(): Painter = painterResource(id = R.drawable.ic_x_social)
}
