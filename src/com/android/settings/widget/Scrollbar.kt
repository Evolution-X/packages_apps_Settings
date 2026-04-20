/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.widget

import androidx.compose.foundation.ScrollIndicatorState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The Material 3 scrollbar, for a [state] that may still be null. */
@Composable
fun Modifier.scrollbar(state: ScrollIndicatorState?, orientation: Orientation): Modifier =
    if (state == null) {
        this
    } else {
        nonInteractiveScrollbar(state = state, orientation = orientation)
    }
