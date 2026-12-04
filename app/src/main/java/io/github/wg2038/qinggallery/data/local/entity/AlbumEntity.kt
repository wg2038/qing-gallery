package io.github.wg2038.qinggallery.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.wg2038.qinggallery.domain.model.AlbumCoverShape
import io.github.wg2038.qinggallery.domain.model.CustomAlbum

@Entity(
    tableName = "custom_albums",
    indices = [
        Index(value = ["isPinned", "sortOrder", "updatedAtMillis"]),
    ],
)
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val customCoverMediaId: Long? = null,
    val shapeStyle: String = AlbumCoverShape.ROUNDED_RECT.name,
    val isPinned: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "album_media_cross_ref",
    primaryKeys = ["albumId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["albumId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["albumId"]),
        Index(value = ["mediaId"]),
    ],
)
data class AlbumMediaCrossRef(
    val albumId: Long,
    val mediaId: Long,
    val addedAtMillis: Long,
)

data class CustomAlbumSummaryRow(
    val id: Long,
    val name: String,
    val customCoverMediaId: Long?,
    val shapeStyle: String,
    val isPinned: Boolean,
    val sortOrder: Int,
    val updatedAtMillis: Long,
    val itemCount: Int,
    val coverUri: String?,
) {
    fun toDomain(): CustomAlbum = CustomAlbum(
        id = id,
        name = name,
        itemCount = itemCount,
        coverUri = coverUri,
        customCoverMediaId = customCoverMediaId,
        shapeStyle = AlbumCoverShape.fromStorage(shapeStyle),
        isPinned = isPinned,
        sortOrder = sortOrder,
        updatedAtMillis = updatedAtMillis,
    )
}
