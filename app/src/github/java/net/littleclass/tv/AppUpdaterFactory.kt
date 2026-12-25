package net.littleclass.tv

import android.content.Context

internal fun createAppUpdater(context: Context): AppUpdater = GitHubUpdater(context)
