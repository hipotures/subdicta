package io.github.hipotures.subdicta.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import io.github.hipotures.subdicta.ThemeChoice
import themechanics.compose.TheMechanicsTheme
import themechanics.compose.TmThemeName

/**
 * Colors, type, shapes and geometry all come from The Mechanics
 * (third_party/the-mechanics, package themechanics.compose), as in b-ring;
 * this app defines no palette of its own.
 */
@Composable
fun ThemeChoice.resolve(): TmThemeName = when (this) {
    ThemeChoice.SYSTEM -> if (isSystemInDarkTheme()) TmThemeName.Dark else TmThemeName.Light
    ThemeChoice.LIGHT -> TmThemeName.Light
    ThemeChoice.DARK -> TmThemeName.Dark
    ThemeChoice.COFFEE -> TmThemeName.Coffee
}

@Composable
fun SubdictaTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    TheMechanicsTheme(theme = choice.resolve(), content = content)
}
