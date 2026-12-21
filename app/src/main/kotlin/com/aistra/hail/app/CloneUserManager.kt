package com.aistra.hail.app

import android.content.pm.PackageManager
import androidx.preference.PreferenceManager
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.utils.HShell
import com.aistra.hail.utils.HShizuku
import rikka.shizuku.Shizuku

/**
 * Root-preferred, Shizuku-fallback operations for Honor's app-clone profile.
 * Every package operation explicitly targets a secondary Android user and never user 0.
 */
object CloneUserManager {
    private const val KEY_USER_ID = "hail_duo_clone_user_id"
    private val preferences get() = PreferenceManager.getDefaultSharedPreferences(app)
    private var cachedUserId = -1
    @Volatile private var disabledPackages: Set<String> = emptySet()
    @Volatile private var cacheUserId = -1

    val userId: Int
        get() = if (cachedUserId > 0) cachedUserId else preferences.getInt(KEY_USER_ID, -1)

    fun setUserId(value: Int): Boolean {
        if (value <= 0) return false
        cachedUserId = value
        preferences.edit().putInt(KEY_USER_ID, value).apply()
        cacheUserId = -1
        return true
    }

    /** Root is preferred; Shizuku shell is used only when Root is unavailable. */
    fun hasExecutionPermission(): Boolean =
        HShell.checkSU || (runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false))

    fun executeCommand(command: String): Pair<Int, String?> {
        if (HShell.checkSU) return HShell.execute(command, root = true)
        val shizukuReady = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (shizukuReady) HShizuku.execute(command, root = false)
        else 1 to "Neither Root nor authorized Shizuku is available"
    }

    fun resolveUserId(): Int {
        userId.takeIf { it > 0 }?.let { return it }
        if (!hasExecutionPermission()) return -1
        val (code, output) = executeCommand("pm list users")
        if (code != 0) return -1
        val userRegex = Regex("""UserInfo\{(\d+):([^:}]+)""")
        val ids = userRegex.findAll(output.orEmpty()).mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it > 0 }.toList()
        val found = ids.firstOrNull { it == 128 } ?: ids.firstOrNull() ?: return -1
        setUserId(found)
        return found
    }

    fun refreshDisabledPackages(): Boolean {
        if (!hasExecutionPermission()) return false
        val id = resolveUserId()
        if (id <= 0) return false
        val (code, output) = executeCommand("pm list packages --user $id -d")
        if (code != 0) return false
        disabledPackages = output.orEmpty().lineSequence()
            .map { it.trim() }.filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }.toSet()
        cacheUserId = id
        return true
    }

    fun isAppFrozen(packageName: String): Boolean {
        if (!PACKAGE_REGEX.matches(packageName)) return false
        val id = resolveUserId()
        if (id <= 0) return false
        if (cacheUserId != id && !refreshDisabledPackages()) return false
        return packageName in disabledPackages
    }

    fun setAppFrozen(packageName: String, frozen: Boolean): Boolean {
        if (!PACKAGE_REGEX.matches(packageName)) return false
        val id = resolveUserId()
        if (id <= 0 || !hasExecutionPermission()) return false
        val command = if (frozen) {
            "am force-stop --user $id $packageName && pm disable-user --user $id $packageName"
        } else {
            "pm enable --user $id $packageName"
        }
        val (code, _) = executeCommand(command)
        if (code != 0) return false
        cacheUserId = -1
        if (!refreshDisabledPackages()) return false
        return (packageName in disabledPackages) == frozen
    }

    fun launchApp(packageName: String): Boolean {
        if (!PACKAGE_REGEX.matches(packageName)) return false
        val id = resolveUserId()
        if (id <= 0 || !hasExecutionPermission()) return false
        val intent = app.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        val component = intent.component ?: intent.resolveActivity(app.packageManager) ?: return false
        val (code, output) = executeCommand("am start --user $id -n ${component.flattenToString()}")
        return code == 0 && !output.orEmpty().contains("Error:")
    }

    private val PACKAGE_REGEX = Regex("""[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+""")
}