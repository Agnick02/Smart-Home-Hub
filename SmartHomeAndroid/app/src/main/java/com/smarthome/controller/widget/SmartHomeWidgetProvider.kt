package com.smarthome.controller.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.smarthome.controller.MainActivity
import com.smarthome.controller.R
import com.smarthome.controller.model.SmartHomePrefs
import com.smarthome.controller.protocol.AtombergApiClient
import com.smarthome.controller.protocol.SmartThingsApiClient
import com.smarthome.controller.protocol.WiproTuyaLanClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Native Android Home-Screen Widget (4x2 resizable).
 * Lets you toggle your Wipro Light, Atomberg Fan, Samsung Fridge mode, and V-Guard Inverter
 * directly from your Android phone's front screen — no PC needed!
 */
class SmartHomeWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE_LIGHT = "com.smarthome.controller.ACTION_TOGGLE_LIGHT"
        const val ACTION_TOGGLE_FAN = "com.smarthome.controller.ACTION_TOGGLE_FAN"
        const val ACTION_CYCLE_FRIDGE = "com.smarthome.controller.ACTION_CYCLE_FRIDGE"
        const val ACTION_CYCLE_INVERTER = "com.smarthome.controller.ACTION_CYCLE_INVERTER"

        private val FRIDGE_MODES = listOf("normal", "extra_fridge", "seasonal", "vacation", "home_alone")
        private val INVERTER_MODES = listOf("ups", "normal", "appliance", "holiday")

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SmartHomeWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                updateSingleWidget(context, manager, id)
            }
        }

        private fun updateSingleWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val state = SmartHomePrefs.load(context)
            val views = RemoteViews(context.packageName, R.layout.widget_smart_home)

            views.setTextViewText(R.id.widget_mode, if (state.demoMode) "DEMO" else "LIVE")
            views.setTextViewText(
                R.id.txt_light_status,
                if (state.light.power) "ON • ${state.light.brightness}%" else "OFF"
            )
            views.setTextViewText(
                R.id.txt_fan_status,
                if (state.fan.power) (if (state.fan.speed == 6) "Boost (6)" else "Spd ${state.fan.speed}") else "OFF"
            )
            val fridgeShort = when (state.fridge.mode) {
                "extra_fridge" -> "Extra"
                "seasonal" -> "Season"
                "vacation" -> "Away"
                "home_alone" -> "Alone"
                else -> "Normal"
            }
            views.setTextViewText(
                R.id.txt_fridge_status,
                "${state.fridge.fridgeTempTarget}°C • $fridgeShort"
            )
            views.setTextViewText(
                R.id.txt_inverter_status,
                "${state.inverter.batteryPercent}% • ${state.inverter.mode.uppercase()}"
            )

            // Header opens full app
            val openAppIntent = Intent(context, MainActivity::class.java)
            val openAppPending = PendingIntent.getActivity(
                context, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header, openAppPending)

            // 1-tap tile broadcasts
            views.setOnClickPendingIntent(R.id.tile_light, actionIntent(context, ACTION_TOGGLE_LIGHT, 1))
            views.setOnClickPendingIntent(R.id.tile_fan, actionIntent(context, ACTION_TOGGLE_FAN, 2))
            views.setOnClickPendingIntent(R.id.tile_fridge, actionIntent(context, ACTION_CYCLE_FRIDGE, 3))
            views.setOnClickPendingIntent(R.id.tile_inverter, actionIntent(context, ACTION_CYCLE_INVERTER, 4))

            manager.updateAppWidget(widgetId, views)
        }

        private fun actionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, SmartHomeWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in setOf(ACTION_TOGGLE_LIGHT, ACTION_TOGGLE_FAN, ACTION_CYCLE_FRIDGE, ACTION_CYCLE_INVERTER)) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val state = SmartHomePrefs.load(context)
                val updated = when (action) {
                    ACTION_TOGGLE_LIGHT -> {
                        val nextLight = state.light.copy(power = !state.light.power)
                        if (!state.demoMode) WiproTuyaLanClient.sendLightState(nextLight)
                        state.copy(light = nextLight)
                    }
                    ACTION_TOGGLE_FAN -> {
                        val nextFan = state.fan.copy(power = !state.fan.power)
                        if (!state.demoMode) {
                            AtombergApiClient.sendCommand(nextFan, JSONObject().put("power", nextFan.power))
                        }
                        state.copy(fan = nextFan)
                    }
                    ACTION_CYCLE_FRIDGE -> {
                        val idx = FRIDGE_MODES.indexOf(state.fridge.mode).coerceAtLeast(0)
                        val nextMode = FRIDGE_MODES[(idx + 1) % FRIDGE_MODES.size]
                        val nextFridge = state.fridge.copy(mode = nextMode)
                        if (!state.demoMode) {
                            SmartThingsApiClient.sendCommands(
                                nextFridge,
                                JSONArray().put(SmartThingsApiClient.cmdSetTemp("cooler", nextFridge.fridgeTempTarget))
                            )
                        }
                        state.copy(fridge = nextFridge)
                    }
                    ACTION_CYCLE_INVERTER -> {
                        val idx = INVERTER_MODES.indexOf(state.inverter.mode).coerceAtLeast(0)
                        val nextMode = INVERTER_MODES[(idx + 1) % INVERTER_MODES.size]
                        state.copy(inverter = state.inverter.copy(mode = nextMode))
                    }
                    else -> state
                }
                SmartHomePrefs.save(context, updated)
                updateAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
