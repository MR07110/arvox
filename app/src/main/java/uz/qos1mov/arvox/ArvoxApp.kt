package uz.qos1mov.arvox

import android.app.Application

class ArvoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }
}
