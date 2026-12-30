package dev.mirafit

import androidx.compose.runtime.Composable

@Composable internal fun WithAgentPreview(content: @Composable () -> Unit) = content()
@Composable internal fun AgentPreviewSetting(open: (String) -> Unit) {}
@Composable internal fun AgentPreviewNote(place: AppPlace) {}
@Composable internal fun AgentPreviewPage(place: AppPlace, page: String) {}
