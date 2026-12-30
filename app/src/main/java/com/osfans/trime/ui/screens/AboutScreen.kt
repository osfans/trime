/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.osfans.trime.BuildConfig
import com.osfans.trime.R
import com.osfans.trime.ui.common.AppIcon
import com.osfans.trime.ui.preference.Preference
import com.osfans.trime.ui.preference.PreferenceDivider
import com.osfans.trime.ui.preference.PreferenceSection
import com.osfans.trime.util.Const
import com.osfans.trime.util.formatDateTime
import com.osfans.trime.util.toast

@Composable
fun AboutScreen(
    onOpenLicense: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    fun openUri(uri: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
        }.onFailure {
            context.toast(it)
        }
    }

    val buildTimestamp = remember { formatDateTime(BuildConfig.BUILD_TIMESTAMP) }
    val buildInfo =
        stringResource(
            R.string.build_info_format,
            BuildConfig.BUILDER,
            BuildConfig.BUILD_COMMIT_HASH,
            buildTimestamp,
        )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        item(key = "about-header", contentType = "about-header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp)
                    .padding(top = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon()
            }
        }
        item(key = "about-version", contentType = "settings-section") {
            PreferenceSection(title = stringResource(R.string.section_version)) {
                Preference(
                    title = stringResource(R.string.current_version),
                    summary = Const.VERSION_NAME,
                    icon = R.drawable.ic_sym_info_24,
                    onClick = {
                        openUri("${BuildConfig.BUILD_GIT_REPO}/commit/${BuildConfig.BUILD_COMMIT_HASH}")
                    },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.librime_version),
                    summary = BuildConfig.LIBRIME_VERSION,
                    icon = R.drawable.ic_sym_memory_24,
                    onClick = {
                        val hash = getCommitFromVersionName(BuildConfig.LIBRIME_VERSION)
                        openUri("${Const.LIBRIME_URL}/commit/$hash")
                    },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.opencc_version),
                    summary = BuildConfig.OPENCC_VERSION,
                    icon = R.drawable.ic_sym_translate_24,
                    onClick = {
                        val hash = getCommitFromVersionName(BuildConfig.OPENCC_VERSION)
                        openUri("${Const.OPENCC_URL}/commit/$hash")
                    },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.build_info),
                    summary = buildInfo,
                    summaryMaxLines = Int.MAX_VALUE,
                    icon = R.drawable.ic_sym_fingerprint_24,
                    onClick = {
                        val clipboard =
                            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("build info", buildInfo))
                        if (clipboard.hasPrimaryClip()) {
                            context.toast(R.string.copy_done)
                        }
                    },
                )
            }
        }
        item(key = "about-links", contentType = "settings-section") {
            PreferenceSection(title = stringResource(R.string.section_links)) {
                Preference(
                    title = stringResource(R.string.privacy_policy),
                    icon = R.drawable.ic_sym_privacy_tip_24,
                    onClick = { openUri(Const.PRIVACY_POLICY_URL) },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.source_code),
                    summary = BuildConfig.BUILD_GIT_REPO,
                    icon = R.drawable.ic_sym_code_24,
                    onClick = { openUri(BuildConfig.BUILD_GIT_REPO) },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.license),
                    summary = Const.LICENSE_SPDX_ID,
                    icon = R.drawable.ic_sym_description_24,
                    onClick = { openUri(Const.LICENSE_URL) },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.open_source_licenses),
                    summary = stringResource(R.string.licenses_of_third_party_libraries),
                    icon = R.drawable.ic_sym_library_books_24,
                    onClick = onOpenLicense,
                )
            }
        }
        item(key = "about-community", contentType = "settings-section") {
            PreferenceSection(title = stringResource(R.string.section_community)) {
                Preference(
                    title = stringResource(R.string.qq_group_1),
                    summary = Const.QQ_GROUP_1_NUM,
                    icon = R.drawable.ic_sym_forum_24,
                    onClick = { openUri(Const.QQ_GROUP_1_URL) },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.qq_group_2),
                    summary = Const.QQ_GROUP_2_NUM,
                    icon = R.drawable.ic_sym_forum_24,
                    onClick = { openUri(Const.QQ_GROUP_2_URL) },
                )
                PreferenceDivider()
                Preference(
                    title = stringResource(R.string.rime_qq_group),
                    summary = Const.RIME_QQ_GROUP_NUM,
                    icon = R.drawable.ic_sym_forum_24,
                    onClick = { openUri(Const.RIME_QQ_GROUP_URL) },
                )
            }
        }
    }
}

private val DASH_G_PATTERN = Regex("^(.*-g)([0-9a-f]+)(.*)$")
private val COMMON_PATTERN = Regex("^([^-]*)(-.*)$")

private fun getCommitFromVersionName(versionCode: String): String {
    val dashG = DASH_G_PATTERN.find(versionCode)?.groupValues?.get(2)
    val common = COMMON_PATTERN.find(versionCode)?.groupValues?.get(1)
    return dashG ?: common ?: versionCode
}
