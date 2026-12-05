package com.meow.straynet.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.meow.straynet.StrayNetApplication

/** Resolves the manually-wired application singleton from any composable. No Hilt/Dagger here. */
@Composable
fun rememberApp(): StrayNetApplication {
    val context = LocalContext.current.applicationContext
    return context as StrayNetApplication
}

fun Context.asStrayNetApp(): StrayNetApplication = applicationContext as StrayNetApplication
