package com.godbeast.datamonitor.`data`

import androidx.room.InvalidationTracker
import androidx.room.RoomOpenDelegate
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.room.util.TableInfo
import androidx.room.util.TableInfo.Companion.read
import androidx.room.util.dropFtsSyncTriggers
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import javax.`annotation`.processing.Generated
import kotlin.Lazy
import kotlin.String
import kotlin.Suppress
import kotlin.collections.List
import kotlin.collections.Map
import kotlin.collections.MutableList
import kotlin.collections.MutableMap
import kotlin.collections.MutableSet
import kotlin.collections.Set
import kotlin.collections.mutableListOf
import kotlin.collections.mutableMapOf
import kotlin.collections.mutableSetOf
import kotlin.reflect.KClass

@Generated(value = ["androidx.room.RoomProcessor"])
@Suppress(names = ["UNCHECKED_CAST", "DEPRECATION", "REDUNDANT_PROJECTION", "REMOVAL"])
public class FlowMeterDatabase_Impl : FlowMeterDatabase() {
  private val _appAlertDao: Lazy<AppAlertDao> = lazy {
    AppAlertDao_Impl(this)
  }

  private val _appLimitDao: Lazy<AppLimitDao> = lazy {
    AppLimitDao_Impl(this)
  }

  protected override fun createOpenDelegate(): RoomOpenDelegate {
    val _openDelegate: RoomOpenDelegate = object : RoomOpenDelegate(8, "19e8982c40e33b209ee53d5e0d42c877", "5136e224701ca4b6978910b494032ef3") {
      public override fun createAllTables(connection: SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS `app_alerts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `appName` TEXT, `packageName` TEXT, `rxBytes` INTEGER NOT NULL, `txBytes` INTEGER NOT NULL, `speed` INTEGER NOT NULL, `isMuted` INTEGER NOT NULL, `alertType` TEXT NOT NULL, `limitValue` INTEGER NOT NULL)")
        connection.execSQL("CREATE TABLE IF NOT EXISTS `app_limits` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `dataLimit` INTEGER NOT NULL, `limitType` TEXT NOT NULL, `networkType` TEXT NOT NULL, `currentUsage` INTEGER NOT NULL, `currentWifiUsage` INTEGER NOT NULL, `currentMobileUsage` INTEGER NOT NULL, `isBlocked` INTEGER NOT NULL, `lastResetTime` INTEGER NOT NULL, `wifiDataLimit` INTEGER NOT NULL, `mobileDataLimit` INTEGER NOT NULL, `isWifiBlocked` INTEGER NOT NULL, `isMobileBlocked` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `isAlwaysBlocked` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
        connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        connection.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '19e8982c40e33b209ee53d5e0d42c877')")
      }

      public override fun dropAllTables(connection: SQLiteConnection) {
        connection.execSQL("DROP TABLE IF EXISTS `app_alerts`")
        connection.execSQL("DROP TABLE IF EXISTS `app_limits`")
      }

      public override fun onCreate(connection: SQLiteConnection) {
      }

      public override fun onOpen(connection: SQLiteConnection) {
        internalInitInvalidationTracker(connection)
      }

      public override fun onPreMigrate(connection: SQLiteConnection) {
        dropFtsSyncTriggers(connection)
      }

      public override fun onPostMigrate(connection: SQLiteConnection) {
      }

      public override fun onValidateSchema(connection: SQLiteConnection): RoomOpenDelegate.ValidationResult {
        val _columnsAppAlerts: MutableMap<String, TableInfo.Column> = mutableMapOf()
        _columnsAppAlerts.put("id", TableInfo.Column("id", "INTEGER", true, 1, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("timestamp", TableInfo.Column("timestamp", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("appName", TableInfo.Column("appName", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("packageName", TableInfo.Column("packageName", "TEXT", false, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("rxBytes", TableInfo.Column("rxBytes", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("txBytes", TableInfo.Column("txBytes", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("speed", TableInfo.Column("speed", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("isMuted", TableInfo.Column("isMuted", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("alertType", TableInfo.Column("alertType", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppAlerts.put("limitValue", TableInfo.Column("limitValue", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        val _foreignKeysAppAlerts: MutableSet<TableInfo.ForeignKey> = mutableSetOf()
        val _indicesAppAlerts: MutableSet<TableInfo.Index> = mutableSetOf()
        val _infoAppAlerts: TableInfo = TableInfo("app_alerts", _columnsAppAlerts, _foreignKeysAppAlerts, _indicesAppAlerts)
        val _existingAppAlerts: TableInfo = read(connection, "app_alerts")
        if (!_infoAppAlerts.equals(_existingAppAlerts)) {
          return RoomOpenDelegate.ValidationResult(false, """
              |app_alerts(com.godbeast.datamonitor.data.AppAlert).
              | Expected:
              |""".trimMargin() + _infoAppAlerts + """
              |
              | Found:
              |""".trimMargin() + _existingAppAlerts)
        }
        val _columnsAppLimits: MutableMap<String, TableInfo.Column> = mutableMapOf()
        _columnsAppLimits.put("packageName", TableInfo.Column("packageName", "TEXT", true, 1, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("appName", TableInfo.Column("appName", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("dataLimit", TableInfo.Column("dataLimit", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("limitType", TableInfo.Column("limitType", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("networkType", TableInfo.Column("networkType", "TEXT", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("currentUsage", TableInfo.Column("currentUsage", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("currentWifiUsage", TableInfo.Column("currentWifiUsage", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("currentMobileUsage", TableInfo.Column("currentMobileUsage", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("isBlocked", TableInfo.Column("isBlocked", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("lastResetTime", TableInfo.Column("lastResetTime", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("wifiDataLimit", TableInfo.Column("wifiDataLimit", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("mobileDataLimit", TableInfo.Column("mobileDataLimit", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("isWifiBlocked", TableInfo.Column("isWifiBlocked", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("isMobileBlocked", TableInfo.Column("isMobileBlocked", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("isEnabled", TableInfo.Column("isEnabled", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        _columnsAppLimits.put("isAlwaysBlocked", TableInfo.Column("isAlwaysBlocked", "INTEGER", true, 0, null, TableInfo.CREATED_FROM_ENTITY))
        val _foreignKeysAppLimits: MutableSet<TableInfo.ForeignKey> = mutableSetOf()
        val _indicesAppLimits: MutableSet<TableInfo.Index> = mutableSetOf()
        val _infoAppLimits: TableInfo = TableInfo("app_limits", _columnsAppLimits, _foreignKeysAppLimits, _indicesAppLimits)
        val _existingAppLimits: TableInfo = read(connection, "app_limits")
        if (!_infoAppLimits.equals(_existingAppLimits)) {
          return RoomOpenDelegate.ValidationResult(false, """
              |app_limits(com.godbeast.datamonitor.data.AppLimit).
              | Expected:
              |""".trimMargin() + _infoAppLimits + """
              |
              | Found:
              |""".trimMargin() + _existingAppLimits)
        }
        return RoomOpenDelegate.ValidationResult(true, null)
      }
    }
    return _openDelegate
  }

  protected override fun createInvalidationTracker(): InvalidationTracker {
    val _shadowTablesMap: MutableMap<String, String> = mutableMapOf()
    val _viewTables: MutableMap<String, Set<String>> = mutableMapOf()
    return InvalidationTracker(this, _shadowTablesMap, _viewTables, "app_alerts", "app_limits")
  }

  public override fun clearAllTables() {
    super.performClear(false, "app_alerts", "app_limits")
  }

  protected override fun getRequiredTypeConverterClasses(): Map<KClass<*>, List<KClass<*>>> {
    val _typeConvertersMap: MutableMap<KClass<*>, List<KClass<*>>> = mutableMapOf()
    _typeConvertersMap.put(AppAlertDao::class, AppAlertDao_Impl.getRequiredConverters())
    _typeConvertersMap.put(AppLimitDao::class, AppLimitDao_Impl.getRequiredConverters())
    return _typeConvertersMap
  }

  public override fun getRequiredAutoMigrationSpecClasses(): Set<KClass<out AutoMigrationSpec>> {
    val _autoMigrationSpecsSet: MutableSet<KClass<out AutoMigrationSpec>> = mutableSetOf()
    return _autoMigrationSpecsSet
  }

  public override fun createAutoMigrations(autoMigrationSpecs: Map<KClass<out AutoMigrationSpec>, AutoMigrationSpec>): List<Migration> {
    val _autoMigrations: MutableList<Migration> = mutableListOf()
    return _autoMigrations
  }

  public override fun appAlertDao(): AppAlertDao = _appAlertDao.value

  public override fun appLimitDao(): AppLimitDao = _appLimitDao.value
}
