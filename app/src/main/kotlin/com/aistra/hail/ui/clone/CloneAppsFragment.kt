package com.aistra.hail.ui.clone

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.aistra.hail.R
import com.aistra.hail.app.CloneUserManager
import com.aistra.hail.databinding.FragmentAppsBinding
import com.aistra.hail.ui.main.MainFragment
import com.aistra.hail.utils.HShell
import com.aistra.hail.utils.HUI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The original Hail app-selection page, backed only by the Honor clone user. */
class CloneAppsFragment : MainFragment() {
    private var _binding: FragmentAppsBinding? = null
    private val binding get() = _binding!!
    private lateinit var adapter: CloneAppsAdapter
    private var loading = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAppsBinding.inflate(inflater, container, false)
        adapter = CloneAppsAdapter()
        binding.recyclerView.apply {
            layoutManager = GridLayoutManager(activity, resources.getInteger(R.integer.apps_span))
            adapter = this@CloneAppsFragment.adapter
            activity.appbar.setLiftOnScrollTargetView(this)
        }
        binding.refresh.setOnRefreshListener { loadCloneApps() }
        loadCloneApps()
        return binding.root
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun loadCloneApps() {
        if (loading || _binding == null) return
        if (!CloneUserManager.hasRootPermission()) {
            HUI.showToast(R.string.permission_denied)
            binding.refresh.isRefreshing = false
            return
        }
        loading = true
        binding.refresh.isRefreshing = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val usersOutput = HShell.execute("pm list users", root = true).second.orEmpty()
                    val userRegex = Regex("""UserInfo\{(\d+):([^:}]+)""")
                    val userId = userRegex.findAll(usersOutput).mapNotNull { it.groupValues[1].toIntOrNull() }
                        .firstOrNull { it == 128 }
                        ?: userRegex.findAll(usersOutput).mapNotNull { it.groupValues[1].toIntOrNull() }
                            .firstOrNull { it > 0 }
                        ?: return@withContext -1 to emptyList<CloneAppItem>()
                    CloneUserManager.setUserId(userId)
                    val output = HShell.execute("pm list packages --user $userId -3", root = true)
                    if (output.first != 0) throw IllegalStateException(output.second ?: "Unable to list clone apps")
                    CloneUserManager.refreshDisabledPackages()
                    val pm = requireContext().packageManager
                    val items = output.second.orEmpty().lineSequence().map { it.trim() }
                        .filter { it.startsWith("package:") }.map { it.removePrefix("package:").trim() }
                        .filter { PACKAGE_REGEX.matches(it) && it != requireContext().packageName }
                        .distinct().mapNotNull { pkg ->
                            runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()?.let(::CloneAppItem)
                        }.sortedBy { it.applicationInfo.loadLabel(pm).toString().lowercase() }.toList()
                    userId to items
                }
                adapter.submitList(result.second)
                if (result.first < 0) HUI.showToast(R.string.clone_no_users)
            } catch (e: Exception) {
                HUI.showToast(R.string.operation_failed, e.message ?: "Shizuku")
            } finally {
                loading = false
                if (_binding != null) binding.refresh.isRefreshing = false
            }
        }
    }

    companion object {
        private val PACKAGE_REGEX = Regex("""[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+""")
    }
}