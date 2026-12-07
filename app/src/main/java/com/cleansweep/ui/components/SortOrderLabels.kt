/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.components

import androidx.annotation.StringRes
import com.cleansweep.R
import com.cleansweep.domain.model.MediaSortOrder

/**
 * Single source of truth for the user facing name of every [MediaSortOrder].
 *
 * Keeping it here means the to-do list, the create-task dialog and the swiper top bar can never
 * drift apart, and the Chinese translation only has to be written once.
 */
@StringRes
fun sortOrderLabelRes(order: MediaSortOrder): Int = when (order) {
    MediaSortOrder.DATE_TAKEN_DESC -> R.string.sort_media_date_taken_desc
    MediaSortOrder.DATE_TAKEN_ASC -> R.string.sort_media_date_taken_asc
    MediaSortOrder.DATE_MODIFIED_DESC -> R.string.sort_media_date_modified_desc
    MediaSortOrder.DATE_MODIFIED_ASC -> R.string.sort_media_date_modified_asc
    MediaSortOrder.NAME_ASC -> R.string.sort_media_name_asc
    MediaSortOrder.NAME_DESC -> R.string.sort_media_name_desc
    MediaSortOrder.SIZE_DESC -> R.string.sort_media_size_desc
    MediaSortOrder.SIZE_ASC -> R.string.sort_media_size_asc
}
