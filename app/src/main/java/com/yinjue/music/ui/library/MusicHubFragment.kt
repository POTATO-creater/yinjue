package com.yinjue.music.ui.library

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import com.google.android.material.tabs.TabLayout
import com.yinjue.music.R
import com.yinjue.music.databinding.FragmentMusicHubBinding
import com.yinjue.music.ui.download.DownloadFragment

/**
 * 音乐库 = 下载 + 本地合并（原两个 Tab 合一）。
 *
 * 两个子页签各挂载一个已有的 Fragment（DownloadFragment / LibraryFragment），
 * 用 show/hide 切换，不重写它们的任何逻辑。子 Fragment 用 childFragmentManager
 * 管理，生命周期跟随本页。
 */
class MusicHubFragment : Fragment() {

    private var _binding: FragmentMusicHubBinding? = null
    private val binding get() = _binding!!

    private val downloadFragment = DownloadFragment()
    private val libraryFragment = LibraryFragment()

    private var current = TAG_DOWNLOAD

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMusicHubBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 视图重建时 childFragmentManager 里可能还留着旧实例，先找回
        val existingDownload = childFragmentManager.findFragmentByTag(TAG_DOWNLOAD)
        val existingLibrary = childFragmentManager.findFragmentByTag(TAG_LIBRARY)
        val dl = (existingDownload as? DownloadFragment) ?: downloadFragment
        val lib = (existingLibrary as? LibraryFragment) ?: libraryFragment

        childFragmentManager.commit {
            if (existingDownload == null) add(R.id.hub_container, dl, TAG_DOWNLOAD)
            if (existingLibrary == null) add(R.id.hub_container, lib, TAG_LIBRARY)
            hide(lib)
            show(dl)
        }
        current = TAG_DOWNLOAD

        binding.hubTabs.addTab(
            binding.hubTabs.newTab().setText(R.string.hub_download).setTag(TAG_DOWNLOAD)
        )
        binding.hubTabs.addTab(
            binding.hubTabs.newTab().setText(R.string.hub_local).setTag(TAG_LIBRARY)
        )
        binding.hubTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val tag = tab.tag as? String ?: TAG_DOWNLOAD
                switchTo(tag)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.hubTabs.getTabAt(0)?.select()
    }

    private fun switchTo(tag: String) {
        if (tag == current) return
        current = tag
        childFragmentManager.commit {
            for (f in childFragmentManager.fragments) {
                if (f.tag == tag) show(f) else hide(f)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG_DOWNLOAD = "hub_download"
        private const val TAG_LIBRARY = "hub_library"
    }
}
