package com.nuvio.tv.ui.screens.iptv

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class LiveGuideMultiPlaylistUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun `expanding secondary playlist header and pressing RIGHT or OK on its category triggers silent cross-playlist open`() {
        val headerBFocus = FocusRequester()
        val catBFocus = FocusRequester()
        val channelListFocus = FocusRequester()
        var expandedB by mutableStateOf(false)
        var loadCalled = 0
        var focusedB = 0
        val opened = mutableListOf<Pair<String, String>>()

        rule.setContent {
            NuvioTheme {
                Column(Modifier.width(240.dp)) {
                    GuidePlaylistSectionHeader(
                        name = "Playlist B",
                        badge = if (expandedB) "2" else "",
                        expanded = expandedB,
                        isActive = false,
                        focusRequester = headerBFocus,
                        upFocus = null,
                        topSpacing = false,
                        onToggle = {
                            expandedB = !expandedB
                            if (expandedB) loadCalled++
                        },
                        onMoveRight = {
                            if (!expandedB) {
                                expandedB = true
                                loadCalled++
                            }
                        },
                    )
                    if (expandedB) {
                        GuideCategoryRow(
                            label = "Cinema B",
                            selected = false,
                            focusRequester = catBFocus,
                            rightFocus = channelListFocus,
                            indented = true,
                            onFocused = { focusedB++ },
                            onRight = { opened += "accB" to "10" },
                            onClick = { opened += "accB" to "10" },
                        )
                    }
                }
            }
        }

        // Focus collapsed Playlist B header and press RIGHT -> expands & loads on demand.
        rule.runOnIdle { headerBFocus.requestFocus() }
        rule.onNodeWithText("Playlist B").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.runOnIdle {
            assertTrue(expandedB)
            assertEquals(1, loadCalled)
        }
        rule.onNodeWithText("Cinema B").assertIsDisplayed()

        // Move focus down onto Cinema B -> focusing does NOT open it yet.
        rule.runOnIdle { catBFocus.requestFocus() }
        rule.onNodeWithText("Cinema B").assertIsFocused()
        rule.runOnIdle { assertEquals(emptyList<Pair<String, String>>(), opened) }

        // Press RIGHT on Cinema B -> triggers cross-playlist open.
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.runOnIdle { assertEquals(listOf("accB" to "10"), opened) }

        // Press OK on Cinema B -> also triggers cross-playlist open.
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.runOnIdle { assertEquals(listOf("accB" to "10", "accB" to "10"), opened) }
    }
}
