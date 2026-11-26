package com.spekterm.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spekterm.android.desktop.SessionsView.RowState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The state of an idle agent with background work, and how it shares a line (`idle-in-background` D4). */
@RunWith(AndroidJUnit4::class)
class StateLabelTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun idleWithWorkInTheBackgroundSaysSo() {
        compose.setContent {
            English {
                androidx.compose.foundation.layout.Column {
                    StateLabel(RowState.IDLE, inBackground = true)
                    StateLabel(RowState.IDLE)
                    StateLabel(RowState.READY, inBackground = true)
                }
            }
        }
        compose.onNodeWithText("Idle · running in background").assertIsDisplayed()
        compose.onNodeWithText("Idle").assertIsDisplayed()
        compose.onNodeWithText("Waiting for you").assertIsDisplayed()
    }

    /** [start] and [label] as boxes needing those widths, in a 300 dp line with 8 dp between them. */
    private fun share(start: Dp, label: Dp) {
        compose.setContent {
            Box(Modifier.width(300.dp)) {
                ShareRow(
                    start = { Box(Modifier.width(start).height(10.dp).testTag("start")) },
                    label = { Box(Modifier.width(label).height(10.dp).testTag("label")) },
                )
            }
        }
    }

    private fun width(tag: String): Dp = compose.onNodeWithTag(tag).getBoundsInRoot().width

    private fun near(expected: Dp, actual: Dp) = assertTrue("expected $expected, was $actual", kotlin.math.abs((expected - actual).value) <= 1f)

    @Test
    fun aShortNameAndTheStateBothWhole() {
        share(60.dp, 177.dp)
        near(60.dp, width("start"))
        near(177.dp, width("label"))
    }

    @Test
    fun aLongNameKeepsHalfAndTheStateTheRest() {
        share(400.dp, 177.dp)
        near(146.dp, width("start"))
        near(146.dp, width("label"))
    }

    @Test
    fun aLongNameBesideAShortStateKeepsWhatTheStateLeaves() {
        share(400.dp, 100.dp)
        near(192.dp, width("start"))
        near(100.dp, width("label"))
    }

    @Test
    fun aNameShorterThanHalfKeepsItsWidth() {
        share(100.dp, 250.dp)
        near(100.dp, width("start"))
        near(192.dp, width("label"))
    }

    @Test
    fun aCutStateKeepsItsWholeWords() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                English {
                    Box(Modifier.width(200.dp)) {
                        StateLabel(RowState.IDLE, Modifier.testTag("state"), inBackground = true)
                    }
                }
            }
        }
        compose.onNodeWithText("Idle · running in background").assertExists()
        assertTrue(width("state") <= 200.dp)
    }
}
