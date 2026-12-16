/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import com.osfans.trime.R
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateFragment
import com.osfans.trime.data.sync.CloudBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「云备份」设置页：WebDAV 地址 / 帐号 / 应用密码由偏好提供者自动渲染，
 * 这里只补三个动作按钮。坚果云帐号密码请在网页版「安全选项」里生成应用密码后填入。
 */
class CloudBackupSettingsFragment :
    PreferenceDelegateFragment(AppPrefs.defaultInstance().cloud) {
    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        addAction(screen, R.string.cloud_backup_test, R.string.cloud_backup_ok) {
            CloudBackup.testConnection()
        }
        addAction(screen, R.string.cloud_backup_now, R.string.cloud_backup_ok) {
            CloudBackup.backup(requireContext())
        }
        addAction(screen, R.string.cloud_backup_restore, R.string.cloud_backup_restored) {
            CloudBackup.restore(requireContext())
        }
    }

    private fun addAction(
        screen: PreferenceScreen,
        @StringRes titleRes: Int,
        @StringRes successRes: Int,
        block: () -> String?,
    ) {
        screen.addPreference(
            Preference(requireContext()).apply {
                title = getString(titleRes)
                isIconSpaceReserved = false
                onPreferenceClickListener = Preference.OnPreferenceClickListener {
                    perform(successRes, block)
                    true
                }
            },
        )
    }

    private fun perform(@StringRes successRes: Int, block: () -> String?) {
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) { block() }
            val text = if (error == null) {
                getString(successRes)
            } else {
                getString(R.string.cloud_backup_failed, error)
            }
            Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()
        }
    }
}
