/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.switches

import android.app.Dialog
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.R
import com.osfans.trime.core.RimeApi
import com.osfans.trime.core.RimeConfig
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.core.RimeSchema
import com.osfans.trime.core.SchemaItem
import com.osfans.trime.daemon.RimeConnection
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.bar.ui.ToolButton
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.dialog.EnabledSchemaPickerDialog
import com.osfans.trime.ime.page.InputBarSpec
import com.osfans.trime.ime.page.InputNavigator
import com.osfans.trime.ime.page.InputPage
import com.osfans.trime.ime.page.InputRoute
import com.osfans.trime.ui.main.settings.ThemePickerDialog
import com.osfans.trime.util.AppUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.kodein.di.DI
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.core.add
import splitties.views.dsl.recyclerview.recyclerView
import splitties.views.recyclerview.gridLayoutManager
import timber.log.Timber

class SwitchOptionPage(di: DI) :
    InputPage(di),
    InputBroadcastReceiver {
    private val service: TrimeInputMethodService by instance()
    private val rime: RimeConnection by instance()
    private val scope: ThemeScope by instance()
    private val navigator: InputNavigator by instance()
    private val theme: Theme get() = scope.theme

    override val route: InputRoute
        get() = InputRoute.Switches

    private fun buildStaticEntries(): Array<SwitchOptionEntry.Static> {
        val floating = service.isFloatingKeyboardActive
        val collapsed = floating && service.isFloatingKeyboardCollapsed
        return buildList {
            add(
                SwitchOptionEntry.Static(
                    context.getString(R.string.theme),
                    R.drawable.ic_sym_palette_24,
                    SwitchOptionEntry.Static.Type.ThemeList,
                ),
            )
            add(
                SwitchOptionEntry.Static(
                    context.getString(R.string.schemata),
                    R.drawable.ic_sym_view_list_24,
                    SwitchOptionEntry.Static.Type.SchemaList,
                ),
            )
            add(
                SwitchOptionEntry.Static(
                    context.getString(R.string.update_config),
                    R.drawable.ic_sym_sync_24,
                    SwitchOptionEntry.Static.Type.UpdateConfig,
                ),
            )
            add(
                SwitchOptionEntry.Static(
                    context.getString(R.string.virtual_keyboard),
                    R.drawable.ic_sym_keyboard_24,
                    SwitchOptionEntry.Static.Type.Keyboard,
                ),
            )
            if (floating) {
                add(
                    SwitchOptionEntry.Static(
                        context.getString(
                            if (collapsed) R.string.floating_keyboard_expand else R.string.floating_keyboard_collapse,
                        ),
                        if (collapsed) R.drawable.ic_sym_expand_more_24 else R.drawable.ic_sym_expand_less_24,
                        SwitchOptionEntry.Static.Type.CollapseExpand,
                    ),
                )
            }
        }.toTypedArray()
    }

    var popupMenu: PopupMenu? = null

    private val saveOptions by lazy {
        RimeConfig.openConfig("default").use {
            it.getList("switcher/save_options", RimeConfig::getString).toSet()
        }
    }

    private val sharedInputState by AppPrefs.defaultInstance().general.sharedInputState

    private suspend fun RimeApi.applyOption(option: String, value: Boolean) {
        setRuntimeOption(option, value)
        // librime restores `var/option/*` into every new session, so writing it
        // would hand this app's choice to every other app.
        if (!sharedInputState.isPerApp() && option in saveOptions) {
            RimeConfig.openUserConfig("user").use {
                it.setBool("var/option/$option", value)
            }
        }
    }

    private fun showDialog(builder: suspend (RimeApi) -> Dialog) {
        rime.launchOnReady { api ->
            service.lifecycleScope.launch {
                service.showDialog(builder(api))
            }
        }
    }

    private val adapter: SwitchOptionAdapter by lazy {
        object : SwitchOptionAdapter() {
            override val scope: ThemeScope = this@SwitchOptionPage.scope

            override fun onItemClick(
                view: View,
                entry: SwitchOptionEntry,
            ) {
                when (entry) {
                    is SwitchOptionEntry.Static -> when (entry.type) {
                        SwitchOptionEntry.Static.Type.SchemaList -> showDialog { r ->
                            EnabledSchemaPickerDialog.build(r, service.lifecycleScope, context) {
                                setNegativeButton(R.string.enable_schemata) { _, _ ->
                                    AppUtils.launchMainToSchemaList(context)
                                }
                            }
                        }

                        SwitchOptionEntry.Static.Type.UpdateConfig -> rime.launchOnReady { r ->
                            r.updateConfig()
                            service.lifecycleScope.launch {
                                Toast.makeText(service, R.string.done, Toast.LENGTH_SHORT).show()
                            }
                        }

                        SwitchOptionEntry.Static.Type.Keyboard -> AppUtils.launchMainToKeyboard(context)

                        SwitchOptionEntry.Static.Type.ThemeList -> showDialog { r ->
                            ThemePickerDialog.build(service.lifecycleScope, context) {
                                r.commitComposition()
                            }
                        }

                        SwitchOptionEntry.Static.Type.CollapseExpand -> {
                            val collapsed = service.isFloatingKeyboardCollapsed
                            navigator.resetTo(InputRoute.Keyboard)
                            service.requestFloatingCollapsed(!collapsed)
                        }
                    }

                    is SwitchOptionEntry.Custom -> {
                        val options = entry.switch.options
                        if (options.isEmpty()) {
                            rime.launchOnReady {
                                val oldValue = it.getRuntimeOption(entry.switch.name)
                                it.applyOption(entry.switch.name, !oldValue)
                            }
                        } else {
                            val popup = PopupMenu(context, view)
                            val menu = popup.menu
                            entry.switch.states.forEachIndexed { i, state ->
                                menu.add(0, 0, 0, state).apply {
                                    setOnMenuItemClickListener {
                                        rime.launchOnReady {
                                            options.forEachIndexed { j, option ->
                                                it.applyOption(option, i == j)
                                            }
                                        }
                                        true
                                    }
                                }
                            }
                            popupMenu?.dismiss()
                            popupMenu = popup
                            popup.show()
                        }
                    }
                }
            }
        }
    }

    val view by lazy {
        context.recyclerView {
            layoutManager = gridLayoutManager(4)
            adapter = this@SwitchOptionPage.adapter
        }
    }

    private var loadGeneration = 0L
    private var submittedSwitches: List<RimeSchema.Switch>? = null
    private var submittedCustomEntries: List<SwitchOptionEntry.Custom> = emptyList()
    private var submittedFloating: Boolean? = null
    private var submittedCollapsed: Boolean? = null

    private fun sameCustomEntries(
        first: List<SwitchOptionEntry.Custom>,
        second: List<SwitchOptionEntry.Custom>,
    ): Boolean = first.size == second.size && first.indices.all {
        first[it].label == second[it].label && first[it].switch == second[it].switch
    }

    private fun submitLoadedSchemaOptionEntries(
        generation: Long,
        switches: List<RimeSchema.Switch>,
        customEntries: List<SwitchOptionEntry.Custom>,
    ) {
        if (generation != loadGeneration) return
        val floating = service.isFloatingKeyboardActive
        val collapsed = floating && service.isFloatingKeyboardCollapsed
        if (switches == submittedSwitches &&
            sameCustomEntries(customEntries, submittedCustomEntries) &&
            floating == submittedFloating &&
            collapsed == submittedCollapsed
        ) {
            return
        }
        submittedSwitches = switches
        submittedCustomEntries = customEntries
        submittedFloating = floating
        submittedCollapsed = collapsed
        adapter.submitList(
            listOf(
                *buildStaticEntries(),
                *customEntries.toTypedArray(),
            ),
        )
    }

    private fun reloadSchemaOptionEntries() {
        val generation = ++loadGeneration
        rime.launchOnReady { api ->
            try {
                val switches = api.currentSchema().switches
                val customEntries = switches.mapNotNull { SwitchOptionEntry.fromSwitch(api, it) }
                service.lifecycleScope.launch {
                    submitLoadedSchemaOptionEntries(generation, switches, customEntries)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to load switch options")
            }
        }
    }

    override fun onRimeSchemaUpdated(schema: SchemaItem) {
        reloadSchemaOptionEntries()
    }

    override fun onRimeOptionUpdated(value: RimeMessage.OptionMessage.Data) {
        reloadSchemaOptionEntries()
    }

    override fun onFloatingStateChanged(
        floating: Boolean,
        collapsed: Boolean,
    ) {
        reloadSchemaOptionEntries()
    }

    private var viewCreated = false

    override fun contentView(): View {
        viewCreated = true
        return view
    }

    override fun refreshColors() {
        if (!viewCreated) return
        (view.adapter as? SwitchOptionAdapter)?.refreshColors()
        settingsButton.refreshColors()
    }

    private val settingsButton by lazy {
        ToolButton(context, R.drawable.ic_sym_settings_24, scope).apply {
            setOnClickListener { AppUtils.launchMainActivity(context) }
        }
    }

    private val barExternalView by lazy {
        context.constraintLayout {
            val size = dp(theme.style.run { candidateViewHeight + commentHeight })
            add(
                settingsButton,
                lParams(size, size) {
                    endOfParent()
                },
            )
        }
    }

    override fun barSpec(): InputBarSpec = InputBarSpec(external = barExternalView)

    override fun onShown() {
        reloadSchemaOptionEntries()
    }

    override fun onHidden() {
        ++loadGeneration
        popupMenu?.dismiss()
        popupMenu = null
    }
}
