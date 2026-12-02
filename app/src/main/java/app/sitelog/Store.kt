package app.sitelog

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App settings (SharedPreferences), with the ones the UI watches exposed as flows. */
object Store {
    private lateinit var prefs: SharedPreferences

    private val _darkMode = MutableStateFlow(false)
    val darkMode: StateFlow<Boolean> = _darkMode
    private val _officer = MutableStateFlow("")
    val officer: StateFlow<String> = _officer
    private val _perPage = MutableStateFlow(2)
    val perPage: StateFlow<Int> = _perPage
    private val _location = MutableStateFlow(true)
    val location: StateFlow<Boolean> = _location

    private val _grid = MutableStateFlow(false)
    val grid: StateFlow<Boolean> = _grid
    private val _mapPage = MutableStateFlow(true)
    val mapPage: StateFlow<Boolean> = _mapPage

    private val _myOfficer = MutableStateFlow<String?>(null)
    /** The user's own name as the planning portal spells it: the Applications tab always opens on their cases. */
    val myOfficer: StateFlow<String?> = _myOfficer
    private val _appFields = MutableStateFlow(AppField.DEFAULT)
    val appFields: StateFlow<Set<AppField>> = _appFields
    private val _appSort = MutableStateFlow(AppSort.Received)
    val appSort: StateFlow<AppSort> = _appSort
    private val _mode = MutableStateFlow(WorkMode.PLANNING)
    /** Planning, Building Control or Planning Enforcement: which sites, visits and tabs the app shows. */
    val mode: StateFlow<WorkMode> = _mode

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _darkMode.value = prefs.getBoolean("dark", false)
        _officer.value = prefs.getString("officer", "") ?: ""
        _perPage.value = prefs.getInt("perPage", 2)
        _location.value = prefs.getBoolean("location", true)
        _grid.value = prefs.getBoolean("grid", false)
        _mapPage.value = prefs.getBoolean("mapPage", true)
        _myOfficer.value = prefs.getString("myOfficer", null)
        _appFields.value = prefs.getStringSet("appFields", null)?.mapNotNull { n -> AppField.entries.firstOrNull { it.name == n } }?.toSet() ?: AppField.DEFAULT
        _appSort.value = AppSort.entries.firstOrNull { it.name == prefs.getString("appSort", null) } ?: AppSort.Received
        _mode.value = WorkMode.of(prefs.getString("mode", null))
    }

    fun setDarkMode(v: Boolean) { _darkMode.value = v; prefs.edit().putBoolean("dark", v).apply() }
    fun setOfficer(v: String) { _officer.value = v; prefs.edit().putString("officer", v).apply() }
    fun setPerPage(v: Int) { _perPage.value = v; prefs.edit().putInt("perPage", v).apply() }
    fun setLocation(v: Boolean) { _location.value = v; prefs.edit().putBoolean("location", v).apply() }

    fun setMapPage(v: Boolean) { _mapPage.value = v; prefs.edit().putBoolean("mapPage", v).apply() }
    fun setGrid(v: Boolean) { _grid.value = v; prefs.edit().putBoolean("grid", v).apply() }

    fun setMyOfficer(v: String?) { _myOfficer.value = v; prefs.edit().putString("myOfficer", v).apply() }
    fun setAppFields(v: Set<AppField>) { _appFields.value = v; prefs.edit().putStringSet("appFields", v.map { it.name }.toSet()).apply() }
    fun setMode(v: WorkMode) { _mode.value = v; prefs.edit().putString("mode", v.key).apply() }
    fun setAppSort(v: AppSort) { _appSort.value = v; prefs.edit().putString("appSort", v.name).apply() }

    fun autoUpdate(ctx: Context) = prefs.getBoolean("autoUpdate", true)
    fun setAutoUpdate(v: Boolean) = prefs.edit().putBoolean("autoUpdate", v).apply()
    fun lastUpdateCheck(ctx: Context) = prefs.getLong("lastUpdateCheck", 0L)
    fun setLastUpdateCheck(ctx: Context, v: Long) = prefs.edit().putLong("lastUpdateCheck", v).apply()
}
