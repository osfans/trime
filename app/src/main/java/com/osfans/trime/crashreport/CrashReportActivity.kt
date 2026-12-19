/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.content.ClipData
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.os.UserManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import com.osfans.trime.BuildConfig
import com.osfans.trime.R
import com.osfans.trime.TrimeApplication
import com.osfans.trime.databinding.ActivityCrashReportBinding
import com.osfans.trime.ui.main.MainActivity
import com.osfans.trime.util.Const
import com.osfans.trime.util.DeviceInfo
import com.osfans.trime.util.Logcat
import com.osfans.trime.util.toast
import splitties.systemservices.clipboardManager

/**
 * Shows a crash report locally and lets the user submit it manually.
 *
 * Layout and report format are adapted from Amaze File Manager's ErrorActivity,
 * which is itself adapted from NewPipe.
 */
class CrashReportActivity : AppCompatActivity() {
    private lateinit var binding: ActivityCrashReportBinding
    private var stackTrace: String = ""
    private var crashedPid: Int? = null
    private var deviceInfo: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityCrashReportBinding.inflate(layoutInflater)
        ViewCompat.setOnApplyWindowInsetsListener(binding.crashRoot) { _, windowInsets ->
            val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            binding.crashRoot.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = systemBars.left
                rightMargin = systemBars.right
                bottomMargin = maxOf(systemBars.bottom, ime.bottom)
            }
            binding.crashToolbar.toolbar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = systemBars.top
            }
            windowInsets
        }
        WindowCompat
            .getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false
        setContentView(binding.root)
        // The activity opened successfully, so the notification fallback is not needed.
        CrashNotification.cancel(this)

        setSupportActionBar(binding.crashToolbar.toolbar)
        supportActionBar?.apply {
            setTitle(R.string.crash_report_title)
            setDisplayHomeAsUpEnabled(true)
        }

        bindReport(intent)

        binding.crashCopyButton.setOnClickListener { copyReport() }
        binding.crashGithubButton.setOnClickListener {
            copyReport()
            try {
                startActivity(Intent(Intent.ACTION_VIEW, CrashReport.GITHUB_ISSUE_URL.toUri()))
            } catch (e: Exception) {
                toast(e)
            }
        }
        binding.crashShareButton.setOnClickListener {
            val share =
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, buildMarkdown())
                }
            try {
                startActivity(Intent.createChooser(share, getString(R.string.crash_report_share)))
                CrashReport.clearPending(this)
            } catch (e: Exception) {
                toast(e)
            }
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = navigateToMain()
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        CrashNotification.cancel(this)
        binding.crashCommentBox.text?.clear()
        bindReport(intent)
    }

    private fun bindReport(intent: Intent) {
        val pending = CrashReport.loadPending(this)
        val trace = intent.getStringExtra(CrashReport.EXTRA_STACK_TRACE) ?: pending?.stackTrace
        stackTrace = CrashReport.truncate(trace)
        crashedPid =
            intent.getIntExtra(CrashReport.EXTRA_PID, -1).takeIf { it > 0 }
                ?: pending?.pid
                ?: TrimeApplication.getLastPid()?.takeIf { it > 0 }
        deviceInfo = DeviceInfo.get(this)
        binding.crashStackTraceView.text = stackTrace
        binding.crashDeviceInfoView.text = deviceInfo
        binding.crashLogView.clear()
        binding.crashLogView.setLogcat(Logcat(crashedPid))
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            navigateToMain()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun navigateToMain() {
        if (!UserManagerCompat.isUserUnlocked(this)) {
            toast(R.string.crash_report_unlock_required)
            return
        }
        try {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                },
            )
            CrashReport.clearPending(this)
            finish()
        } catch (e: Exception) {
            toast(e)
        }
    }

    private fun copyReport() {
        clipboardManager.setPrimaryClip(ClipData.newPlainText("crash report", buildMarkdown()))
        CrashReport.clearPending(this)
        // Android 13+ already shows a clipboard toast of its own.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            toast(R.string.crash_report_copied)
        }
    }

    private fun buildMarkdown(): String {
        val comment = binding.crashCommentBox.text?.toString().orEmpty().trim()
        val logcat = CrashReport.truncate(binding.crashLogView.currentLog)
        return buildString {
            append("## Issue explanation (write below this line)\n\n")
            append(comment).append("\n\n")
            append("## Exception\n")
            append("* __App Name:__ ").append(getString(R.string.trime_app_name)).append('\n')
            append("* __Package:__ ").append(BuildConfig.APPLICATION_ID).append('\n')
            append("* __Version:__ ").append(Const.VERSION_NAME).append('\n')
            append("* __OS:__ Android ")
                .append(Build.VERSION.RELEASE)
                .append(" (API ")
                .append(Build.VERSION.SDK_INT)
                .append(")\n")
            append("* __Device:__ ").append(Build.DEVICE).append('\n')
            append("* __Model:__ ").append(Build.MODEL).append('\n')
            append("* __Product:__ ").append(Build.PRODUCT).append('\n')
            append('\n')
            append("## Device info\n```\n")
            append(deviceInfo)
            append("\n```\n\n")
            append("## Logcat\n```\n")
            append(logcat)
            append("\n```\n\n")
            append("<details><summary><b>Crash log</b></summary><p>\n\n")
            append("```\n").append(stackTrace).append("\n```\n")
            append("</details>\n<hr>\n")
        }
    }
}
