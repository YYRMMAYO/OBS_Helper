package com.obshelper.mobile.di

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.obshelper.mobile.data.SecureStore
import com.obshelper.mobile.data.SettingsStore
import com.obshelper.mobile.paired.RecentDevicesStore
import com.obshelper.mobile.session.AppRepository
import com.obshelper.mobile.session.AppViewModel
import com.obshelper.mobile.stream.StreamRuntime

/** 手写依赖容器（3.9.0 不引入 DI 框架）。 */
class AppGraph(context: Context) {
    private val appContext = context.applicationContext

    val secure: SecureStore = SecureStore(appContext)
    val settings: SettingsStore = SettingsStore(appContext)
    val recent: RecentDevicesStore = RecentDevicesStore(appContext)
    val runtime: StreamRuntime = StreamRuntime(appContext)
    val repository: AppRepository = AppRepository(appContext, secure, settings, recent, runtime)

    val viewModelFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer { AppViewModel(repository) }
    }

    fun bootstrap() {
        repository.bootstrap()
    }
}
