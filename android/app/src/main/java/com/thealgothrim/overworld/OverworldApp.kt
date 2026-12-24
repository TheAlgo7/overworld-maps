package com.thealgothrim.overworld

import android.app.Application
import android.content.res.Configuration

class OverworldApp : Application() {
  override fun onCreate() {
    super.onCreate()
    AppModule.init(this)
  }

  /** The phone's language may have changed: Auto follows it. */
  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    AppModule.languageChanged()
  }
}
