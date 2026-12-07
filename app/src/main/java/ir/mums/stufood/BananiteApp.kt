package ir.mums.stufood

import android.app.Application
import ir.mums.stufood.data.InMemoryCookieJar
import ir.mums.stufood.data.StufoodRepository
import ir.mums.stufood.data.UserPrefs

/**
 * Application-wide singletons. We keep one Repository + one CookieJar for the whole
 * app process so the session survives configuration changes (rotations, theme toggle).
 */
class BananiteApp : Application() {

    val cookieJar by lazy { InMemoryCookieJar() }
    val repository by lazy { StufoodRepository(cookieJar, this) }
    val userPrefs by lazy { UserPrefs(this) }
    val updateManager by lazy { ir.mums.stufood.data.UpdateManager(this, userPrefs) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: BananiteApp
            private set
    }
}
