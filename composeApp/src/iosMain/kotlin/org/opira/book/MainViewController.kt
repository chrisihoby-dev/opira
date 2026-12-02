package org.opira.book

import androidx.compose.ui.window.ComposeUIViewController
import org.opira.mobile.App
import platform.UIKit.UIViewController
@Suppress("Unused")
fun MainViewController(): UIViewController {
    return ComposeUIViewController { App() }
}
