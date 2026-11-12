package io.github.qzkasomaluo.pigyai.core.appinfo

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Facts about the installed app that screens show. */
data class AppInfo(val versionName: String)

@Module
@InstallIn(SingletonComponent::class)
object AppInfoModule {

    /**
     * Reads [AppInfo] from the [PackageManager] once and shares it. A lookup failure yields an
     * empty version name rather than crashing a screen.
     */
    @Provides
    @Singleton
    fun provideAppInfo(@ApplicationContext context: Context): AppInfo {
        val versionName = try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                // DEPRECATION: the int-flags overload is the only one before API 33.
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            packageInfo.versionName ?: ""
        } catch (_: PackageManager.NameNotFoundException) {
            ""
        }
        return AppInfo(versionName)
    }
}
