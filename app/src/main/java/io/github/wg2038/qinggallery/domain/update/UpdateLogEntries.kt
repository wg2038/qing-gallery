package io.github.wg2038.qinggallery.domain.update

import androidx.annotation.StringRes
import io.github.wg2038.qinggallery.R

data class UpdateMilestoneEntry(
    val version: String,
    val dateLabel: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val summaryRes: Int,
)

/**
 * Built-in milestone changelog shipped directly inside Qing Gallery so offline users can review
 * engineering releases alongside live GitHub Commits & Releases.
 */
object UpdateLogEntries {
    val builtinEntries: List<UpdateMilestoneEntry> = listOf(
        UpdateMilestoneEntry(
            version = "v1.0.0 · Build 1",
            dateLabel = "2026-12-05",
            titleRes = R.string.changelog_v1_m3e_title,
            summaryRes = R.string.changelog_v1_m3e_desc,
        ),
        UpdateMilestoneEntry(
            version = "Milestone 5–6",
            dateLabel = "2026-12-05",
            titleRes = R.string.changelog_m5_ai_title,
            summaryRes = R.string.changelog_m5_ai_desc,
        ),
        UpdateMilestoneEntry(
            version = "Milestone 3–4",
            dateLabel = "2026-12-05",
            titleRes = R.string.changelog_m3_tools_title,
            summaryRes = R.string.changelog_m3_tools_desc,
        ),
        UpdateMilestoneEntry(
            version = "Milestone 1–2",
            dateLabel = "2026-12-05",
            titleRes = R.string.changelog_m1_core_title,
            summaryRes = R.string.changelog_m1_core_desc,
        ),
    )
}
