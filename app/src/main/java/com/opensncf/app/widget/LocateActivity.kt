package com.opensncf.app.widget

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.opensncf.app.R
import com.opensncf.app.data.AppLocale
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.TrainRepository.LocateResult
import com.opensncf.app.data.catching
import kotlinx.coroutines.launch

/**
 * Прозрачное окно для кнопки GPS на виджете: определить вокзал и поставить его в «Откуда».
 * Окно нужно, чтобы Android выдал геолокацию и можно было спросить разрешение.
 */
class LocateActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Locator.hasPermission(this)) locate()
        else {
            Toast.makeText(this, getString(R.string.toast_no_perm), Toast.LENGTH_LONG).show()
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
        WidgetUpdater.showBusy(applicationContext, getString(R.string.locating))
        lifecycleScope.launch {
            val res = catching { TrainRepository.locateAndApply(applicationContext, explicit = true) }
                .getOrElse { LocateResult.NoLocation }
            val msg = when (res) {
                is LocateResult.Changed -> getString(R.string.w_departure_from, res.from.name)
                is LocateResult.Same -> getString(R.string.locate_at_station, res.from.name)
                LocateResult.NoPermission -> getString(R.string.locate_no_permission)
                LocateResult.NoLocation -> getString(R.string.locate_no_location)
                LocateResult.FarFromMyPlaces -> getString(R.string.locate_far)
                is LocateResult.TooFar -> getString(R.string.locate_too_far, res.nearest.name, Fmt.distance(res.meters))
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            WidgetUpdater.renderAll(applicationContext) // убираем «крутилку»
            if (res is LocateResult.Changed) {
                Prefs(applicationContext).lastError = null
                WidgetUpdater.showBusy(applicationContext, msg)
                WidgetScheduler.refreshNow(applicationContext, force = true, userInitiated = true)
            }
            finish()
        }
    }
}
