package com.polynasia.shotpin

import android.app.Application

class ShotPinApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
