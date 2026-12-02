package com.opensncf.app.widget

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.TrainRepository.LocateResult
import com.opensncf.app.data.catching
import kotlinx.coroutines.launch

/**
 * Прозрачное окно для кнопки 📍 на виджете: определить вокзал по GPS
 * и поставить его в «Откуда». Окно нужно, чтобы Android выдал геолокацию
 * и можно было спросить разрешение.
 */
class LocateActivity : ComponentActivity() {

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Locator.hasPermission(this)) locate()
        else {
            Toast.makeText(this, "Без доступа к геолокации вокзал не определить", Toast.LENGTH_LONG).show()
            WidgetUpdater.renderAll(applicationContext)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Locator.hasPermission(this)) locate()
        else askPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun locate() {
        WidgetUpdater.showBusy(applicationContext, "Определяю, где вы…")
        lifecycleScope.launch {
            val res = catching { TrainRepository.locateAndApply(applicationContext, explicit = true) }
                .getOrElse { LocateResult.NoLocation }
            val msg = when (res) {
                is LocateResult.Changed -> "Отправление: ${res.from.name}"
                is LocateResult.Same -> "Вы у вокзала ${res.from.name}"
                LocateResult.NoPermission -> "Нет доступа к геолокации"
                LocateResult.NoLocation -> "Не удалось определить местоположение. Включите геолокацию."
                LocateResult.FarFromMyPlaces -> "Рядом нет ваших вокзалов"
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            WidgetUpdater.renderAll(applicationContext) // убираем «крутилку»
            if (res is LocateResult.Changed) {
                Prefs(applicationContext).lastError = null
                WidgetUpdater.showBusy(applicationContext, "Отправление: ${res.from.name}")
                WidgetScheduler.refreshNow(applicationContext, force = true, userInitiated = true)
            }
            finish()
        }
    }
}
