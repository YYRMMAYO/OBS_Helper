package com.obshelper.mobile

import android.app.Application
import com.obshelper.mobile.di.AppGraph

class MobileApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.bootstrap()
    }
}
