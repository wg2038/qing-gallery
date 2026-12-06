package io.github.wg2038.qinggallery.ui.components

import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

internal fun quickCountOf(
    cards: List<QuickCollectionSummary>,
    type: QuickCollectionType,
): Int = cards.firstOrNull { it.type == type }?.count ?: 0
