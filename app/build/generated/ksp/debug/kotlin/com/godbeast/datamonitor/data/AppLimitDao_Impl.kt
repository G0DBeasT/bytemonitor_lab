package com.godbeast.datamonitor.`data`

import androidx.room.EntityDeleteOrUpdateAdapter
import androidx.room.EntityInsertAdapter
import androidx.room.RoomDatabase
import androidx.room.coroutines.createFlow
import androidx.room.util.getColumnIndexOrThrow
import androidx.room.util.performSuspending
import androidx.sqlite.SQLiteStatement
import javax.`annotation`.processing.Generated
import kotlin.Boolean
import kotlin.Int
import kotlin.Long
import kotlin.String
import kotlin.Suppress
import kotlin.Unit
import kotlin.collections.List
import kotlin.collections.MutableList
import kotlin.collections.mutableListOf
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.Flow

@Generated(value = ["androidx.room.RoomProcessor"])
@Suppress(names = ["UNCHECKED_CAST", "DEPRECATION", "REDUNDANT_PROJECTION", "REMOVAL"])
public class AppLimitDao_Impl(
  __db: RoomDatabase,
) : AppLimitDao {
  private val __db: RoomDatabase

  private val __insertAdapterOfAppLimit: EntityInsertAdapter<AppLimit>

  private val __deleteAdapterOfAppLimit: EntityDeleteOrUpdateAdapter<AppLimit>

  private val __updateAdapterOfAppLimit: EntityDeleteOrUpdateAdapter<AppLimit>
  init {
    this.__db = __db
    this.__insertAdapterOfAppLimit = object : EntityInsertAdapter<AppLimit>() {
      protected override fun createQuery(): String = "INSERT OR REPLACE INTO `app_limits` (`packageName`,`appName`,`dataLimit`,`limitType`,`networkType`,`currentUsage`,`currentWifiUsage`,`currentMobileUsage`,`isBlocked`,`lastResetTime`,`wifiDataLimit`,`mobileDataLimit`,`isWifiBlocked`,`isMobileBlocked`,`isEnabled`,`isAlwaysBlocked`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: AppLimit) {
        statement.bindText(1, entity.packageName)
        statement.bindText(2, entity.appName)
        statement.bindLong(3, entity.dataLimit)
        statement.bindText(4, entity.limitType)
        statement.bindText(5, entity.networkType)
        statement.bindLong(6, entity.currentUsage)
        statement.bindLong(7, entity.currentWifiUsage)
        statement.bindLong(8, entity.currentMobileUsage)
        val _tmp: Int = if (entity.isBlocked) 1 else 0
        statement.bindLong(9, _tmp.toLong())
        statement.bindLong(10, entity.lastResetTime)
        statement.bindLong(11, entity.wifiDataLimit)
        statement.bindLong(12, entity.mobileDataLimit)
        val _tmp_1: Int = if (entity.isWifiBlocked) 1 else 0
        statement.bindLong(13, _tmp_1.toLong())
        val _tmp_2: Int = if (entity.isMobileBlocked) 1 else 0
        statement.bindLong(14, _tmp_2.toLong())
        val _tmp_3: Int = if (entity.isEnabled) 1 else 0
        statement.bindLong(15, _tmp_3.toLong())
        val _tmp_4: Int = if (entity.isAlwaysBlocked) 1 else 0
        statement.bindLong(16, _tmp_4.toLong())
      }
    }
    this.__deleteAdapterOfAppLimit = object : EntityDeleteOrUpdateAdapter<AppLimit>() {
      protected override fun createQuery(): String = "DELETE FROM `app_limits` WHERE `packageName` = ?"

      protected override fun bind(statement: SQLiteStatement, entity: AppLimit) {
        statement.bindText(1, entity.packageName)
      }
    }
    this.__updateAdapterOfAppLimit = object : EntityDeleteOrUpdateAdapter<AppLimit>() {
      protected override fun createQuery(): String = "UPDATE OR ABORT `app_limits` SET `packageName` = ?,`appName` = ?,`dataLimit` = ?,`limitType` = ?,`networkType` = ?,`currentUsage` = ?,`currentWifiUsage` = ?,`currentMobileUsage` = ?,`isBlocked` = ?,`lastResetTime` = ?,`wifiDataLimit` = ?,`mobileDataLimit` = ?,`isWifiBlocked` = ?,`isMobileBlocked` = ?,`isEnabled` = ?,`isAlwaysBlocked` = ? WHERE `packageName` = ?"

      protected override fun bind(statement: SQLiteStatement, entity: AppLimit) {
        statement.bindText(1, entity.packageName)
        statement.bindText(2, entity.appName)
        statement.bindLong(3, entity.dataLimit)
        statement.bindText(4, entity.limitType)
        statement.bindText(5, entity.networkType)
        statement.bindLong(6, entity.currentUsage)
        statement.bindLong(7, entity.currentWifiUsage)
        statement.bindLong(8, entity.currentMobileUsage)
        val _tmp: Int = if (entity.isBlocked) 1 else 0
        statement.bindLong(9, _tmp.toLong())
        statement.bindLong(10, entity.lastResetTime)
        statement.bindLong(11, entity.wifiDataLimit)
        statement.bindLong(12, entity.mobileDataLimit)
        val _tmp_1: Int = if (entity.isWifiBlocked) 1 else 0
        statement.bindLong(13, _tmp_1.toLong())
        val _tmp_2: Int = if (entity.isMobileBlocked) 1 else 0
        statement.bindLong(14, _tmp_2.toLong())
        val _tmp_3: Int = if (entity.isEnabled) 1 else 0
        statement.bindLong(15, _tmp_3.toLong())
        val _tmp_4: Int = if (entity.isAlwaysBlocked) 1 else 0
        statement.bindLong(16, _tmp_4.toLong())
        statement.bindText(17, entity.packageName)
      }
    }
  }

  public override suspend fun insert(appLimit: AppLimit): Unit = performSuspending(__db, false, true) { _connection ->
    __insertAdapterOfAppLimit.insert(_connection, appLimit)
  }

  public override suspend fun delete(appLimit: AppLimit): Unit = performSuspending(__db, false, true) { _connection ->
    __deleteAdapterOfAppLimit.handle(_connection, appLimit)
  }

  public override suspend fun update(appLimit: AppLimit): Unit = performSuspending(__db, false, true) { _connection ->
    __updateAdapterOfAppLimit.handle(_connection, appLimit)
  }

  public override fun getAllAppLimits(): Flow<List<AppLimit>> {
    val _sql: String = "SELECT * FROM app_limits"
    return createFlow(__db, false, arrayOf("app_limits")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _columnIndexOfPackageName: Int = getColumnIndexOrThrow(_stmt, "packageName")
        val _columnIndexOfAppName: Int = getColumnIndexOrThrow(_stmt, "appName")
        val _columnIndexOfDataLimit: Int = getColumnIndexOrThrow(_stmt, "dataLimit")
        val _columnIndexOfLimitType: Int = getColumnIndexOrThrow(_stmt, "limitType")
        val _columnIndexOfNetworkType: Int = getColumnIndexOrThrow(_stmt, "networkType")
        val _columnIndexOfCurrentUsage: Int = getColumnIndexOrThrow(_stmt, "currentUsage")
        val _columnIndexOfCurrentWifiUsage: Int = getColumnIndexOrThrow(_stmt, "currentWifiUsage")
        val _columnIndexOfCurrentMobileUsage: Int = getColumnIndexOrThrow(_stmt, "currentMobileUsage")
        val _columnIndexOfIsBlocked: Int = getColumnIndexOrThrow(_stmt, "isBlocked")
        val _columnIndexOfLastResetTime: Int = getColumnIndexOrThrow(_stmt, "lastResetTime")
        val _columnIndexOfWifiDataLimit: Int = getColumnIndexOrThrow(_stmt, "wifiDataLimit")
        val _columnIndexOfMobileDataLimit: Int = getColumnIndexOrThrow(_stmt, "mobileDataLimit")
        val _columnIndexOfIsWifiBlocked: Int = getColumnIndexOrThrow(_stmt, "isWifiBlocked")
        val _columnIndexOfIsMobileBlocked: Int = getColumnIndexOrThrow(_stmt, "isMobileBlocked")
        val _columnIndexOfIsEnabled: Int = getColumnIndexOrThrow(_stmt, "isEnabled")
        val _columnIndexOfIsAlwaysBlocked: Int = getColumnIndexOrThrow(_stmt, "isAlwaysBlocked")
        val _result: MutableList<AppLimit> = mutableListOf()
        while (_stmt.step()) {
          val _item: AppLimit
          val _tmpPackageName: String
          _tmpPackageName = _stmt.getText(_columnIndexOfPackageName)
          val _tmpAppName: String
          _tmpAppName = _stmt.getText(_columnIndexOfAppName)
          val _tmpDataLimit: Long
          _tmpDataLimit = _stmt.getLong(_columnIndexOfDataLimit)
          val _tmpLimitType: String
          _tmpLimitType = _stmt.getText(_columnIndexOfLimitType)
          val _tmpNetworkType: String
          _tmpNetworkType = _stmt.getText(_columnIndexOfNetworkType)
          val _tmpCurrentUsage: Long
          _tmpCurrentUsage = _stmt.getLong(_columnIndexOfCurrentUsage)
          val _tmpCurrentWifiUsage: Long
          _tmpCurrentWifiUsage = _stmt.getLong(_columnIndexOfCurrentWifiUsage)
          val _tmpCurrentMobileUsage: Long
          _tmpCurrentMobileUsage = _stmt.getLong(_columnIndexOfCurrentMobileUsage)
          val _tmpIsBlocked: Boolean
          val _tmp: Int
          _tmp = _stmt.getLong(_columnIndexOfIsBlocked).toInt()
          _tmpIsBlocked = _tmp != 0
          val _tmpLastResetTime: Long
          _tmpLastResetTime = _stmt.getLong(_columnIndexOfLastResetTime)
          val _tmpWifiDataLimit: Long
          _tmpWifiDataLimit = _stmt.getLong(_columnIndexOfWifiDataLimit)
          val _tmpMobileDataLimit: Long
          _tmpMobileDataLimit = _stmt.getLong(_columnIndexOfMobileDataLimit)
          val _tmpIsWifiBlocked: Boolean
          val _tmp_1: Int
          _tmp_1 = _stmt.getLong(_columnIndexOfIsWifiBlocked).toInt()
          _tmpIsWifiBlocked = _tmp_1 != 0
          val _tmpIsMobileBlocked: Boolean
          val _tmp_2: Int
          _tmp_2 = _stmt.getLong(_columnIndexOfIsMobileBlocked).toInt()
          _tmpIsMobileBlocked = _tmp_2 != 0
          val _tmpIsEnabled: Boolean
          val _tmp_3: Int
          _tmp_3 = _stmt.getLong(_columnIndexOfIsEnabled).toInt()
          _tmpIsEnabled = _tmp_3 != 0
          val _tmpIsAlwaysBlocked: Boolean
          val _tmp_4: Int
          _tmp_4 = _stmt.getLong(_columnIndexOfIsAlwaysBlocked).toInt()
          _tmpIsAlwaysBlocked = _tmp_4 != 0
          _item = AppLimit(_tmpPackageName,_tmpAppName,_tmpDataLimit,_tmpLimitType,_tmpNetworkType,_tmpCurrentUsage,_tmpCurrentWifiUsage,_tmpCurrentMobileUsage,_tmpIsBlocked,_tmpLastResetTime,_tmpWifiDataLimit,_tmpMobileDataLimit,_tmpIsWifiBlocked,_tmpIsMobileBlocked,_tmpIsEnabled,_tmpIsAlwaysBlocked)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun getAllAppLimitsList(): List<AppLimit> {
    val _sql: String = "SELECT * FROM app_limits"
    return performSuspending(__db, true, false) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _columnIndexOfPackageName: Int = getColumnIndexOrThrow(_stmt, "packageName")
        val _columnIndexOfAppName: Int = getColumnIndexOrThrow(_stmt, "appName")
        val _columnIndexOfDataLimit: Int = getColumnIndexOrThrow(_stmt, "dataLimit")
        val _columnIndexOfLimitType: Int = getColumnIndexOrThrow(_stmt, "limitType")
        val _columnIndexOfNetworkType: Int = getColumnIndexOrThrow(_stmt, "networkType")
        val _columnIndexOfCurrentUsage: Int = getColumnIndexOrThrow(_stmt, "currentUsage")
        val _columnIndexOfCurrentWifiUsage: Int = getColumnIndexOrThrow(_stmt, "currentWifiUsage")
        val _columnIndexOfCurrentMobileUsage: Int = getColumnIndexOrThrow(_stmt, "currentMobileUsage")
        val _columnIndexOfIsBlocked: Int = getColumnIndexOrThrow(_stmt, "isBlocked")
        val _columnIndexOfLastResetTime: Int = getColumnIndexOrThrow(_stmt, "lastResetTime")
        val _columnIndexOfWifiDataLimit: Int = getColumnIndexOrThrow(_stmt, "wifiDataLimit")
        val _columnIndexOfMobileDataLimit: Int = getColumnIndexOrThrow(_stmt, "mobileDataLimit")
        val _columnIndexOfIsWifiBlocked: Int = getColumnIndexOrThrow(_stmt, "isWifiBlocked")
        val _columnIndexOfIsMobileBlocked: Int = getColumnIndexOrThrow(_stmt, "isMobileBlocked")
        val _columnIndexOfIsEnabled: Int = getColumnIndexOrThrow(_stmt, "isEnabled")
        val _columnIndexOfIsAlwaysBlocked: Int = getColumnIndexOrThrow(_stmt, "isAlwaysBlocked")
        val _result: MutableList<AppLimit> = mutableListOf()
        while (_stmt.step()) {
          val _item: AppLimit
          val _tmpPackageName: String
          _tmpPackageName = _stmt.getText(_columnIndexOfPackageName)
          val _tmpAppName: String
          _tmpAppName = _stmt.getText(_columnIndexOfAppName)
          val _tmpDataLimit: Long
          _tmpDataLimit = _stmt.getLong(_columnIndexOfDataLimit)
          val _tmpLimitType: String
          _tmpLimitType = _stmt.getText(_columnIndexOfLimitType)
          val _tmpNetworkType: String
          _tmpNetworkType = _stmt.getText(_columnIndexOfNetworkType)
          val _tmpCurrentUsage: Long
          _tmpCurrentUsage = _stmt.getLong(_columnIndexOfCurrentUsage)
          val _tmpCurrentWifiUsage: Long
          _tmpCurrentWifiUsage = _stmt.getLong(_columnIndexOfCurrentWifiUsage)
          val _tmpCurrentMobileUsage: Long
          _tmpCurrentMobileUsage = _stmt.getLong(_columnIndexOfCurrentMobileUsage)
          val _tmpIsBlocked: Boolean
          val _tmp: Int
          _tmp = _stmt.getLong(_columnIndexOfIsBlocked).toInt()
          _tmpIsBlocked = _tmp != 0
          val _tmpLastResetTime: Long
          _tmpLastResetTime = _stmt.getLong(_columnIndexOfLastResetTime)
          val _tmpWifiDataLimit: Long
          _tmpWifiDataLimit = _stmt.getLong(_columnIndexOfWifiDataLimit)
          val _tmpMobileDataLimit: Long
          _tmpMobileDataLimit = _stmt.getLong(_columnIndexOfMobileDataLimit)
          val _tmpIsWifiBlocked: Boolean
          val _tmp_1: Int
          _tmp_1 = _stmt.getLong(_columnIndexOfIsWifiBlocked).toInt()
          _tmpIsWifiBlocked = _tmp_1 != 0
          val _tmpIsMobileBlocked: Boolean
          val _tmp_2: Int
          _tmp_2 = _stmt.getLong(_columnIndexOfIsMobileBlocked).toInt()
          _tmpIsMobileBlocked = _tmp_2 != 0
          val _tmpIsEnabled: Boolean
          val _tmp_3: Int
          _tmp_3 = _stmt.getLong(_columnIndexOfIsEnabled).toInt()
          _tmpIsEnabled = _tmp_3 != 0
          val _tmpIsAlwaysBlocked: Boolean
          val _tmp_4: Int
          _tmp_4 = _stmt.getLong(_columnIndexOfIsAlwaysBlocked).toInt()
          _tmpIsAlwaysBlocked = _tmp_4 != 0
          _item = AppLimit(_tmpPackageName,_tmpAppName,_tmpDataLimit,_tmpLimitType,_tmpNetworkType,_tmpCurrentUsage,_tmpCurrentWifiUsage,_tmpCurrentMobileUsage,_tmpIsBlocked,_tmpLastResetTime,_tmpWifiDataLimit,_tmpMobileDataLimit,_tmpIsWifiBlocked,_tmpIsMobileBlocked,_tmpIsEnabled,_tmpIsAlwaysBlocked)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun getAppLimit(packageName: String): AppLimit? {
    val _sql: String = "SELECT * FROM app_limits WHERE packageName = ?"
    return performSuspending(__db, true, false) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindText(_argIndex, packageName)
        val _columnIndexOfPackageName: Int = getColumnIndexOrThrow(_stmt, "packageName")
        val _columnIndexOfAppName: Int = getColumnIndexOrThrow(_stmt, "appName")
        val _columnIndexOfDataLimit: Int = getColumnIndexOrThrow(_stmt, "dataLimit")
        val _columnIndexOfLimitType: Int = getColumnIndexOrThrow(_stmt, "limitType")
        val _columnIndexOfNetworkType: Int = getColumnIndexOrThrow(_stmt, "networkType")
        val _columnIndexOfCurrentUsage: Int = getColumnIndexOrThrow(_stmt, "currentUsage")
        val _columnIndexOfCurrentWifiUsage: Int = getColumnIndexOrThrow(_stmt, "currentWifiUsage")
        val _columnIndexOfCurrentMobileUsage: Int = getColumnIndexOrThrow(_stmt, "currentMobileUsage")
        val _columnIndexOfIsBlocked: Int = getColumnIndexOrThrow(_stmt, "isBlocked")
        val _columnIndexOfLastResetTime: Int = getColumnIndexOrThrow(_stmt, "lastResetTime")
        val _columnIndexOfWifiDataLimit: Int = getColumnIndexOrThrow(_stmt, "wifiDataLimit")
        val _columnIndexOfMobileDataLimit: Int = getColumnIndexOrThrow(_stmt, "mobileDataLimit")
        val _columnIndexOfIsWifiBlocked: Int = getColumnIndexOrThrow(_stmt, "isWifiBlocked")
        val _columnIndexOfIsMobileBlocked: Int = getColumnIndexOrThrow(_stmt, "isMobileBlocked")
        val _columnIndexOfIsEnabled: Int = getColumnIndexOrThrow(_stmt, "isEnabled")
        val _columnIndexOfIsAlwaysBlocked: Int = getColumnIndexOrThrow(_stmt, "isAlwaysBlocked")
        val _result: AppLimit?
        if (_stmt.step()) {
          val _tmpPackageName: String
          _tmpPackageName = _stmt.getText(_columnIndexOfPackageName)
          val _tmpAppName: String
          _tmpAppName = _stmt.getText(_columnIndexOfAppName)
          val _tmpDataLimit: Long
          _tmpDataLimit = _stmt.getLong(_columnIndexOfDataLimit)
          val _tmpLimitType: String
          _tmpLimitType = _stmt.getText(_columnIndexOfLimitType)
          val _tmpNetworkType: String
          _tmpNetworkType = _stmt.getText(_columnIndexOfNetworkType)
          val _tmpCurrentUsage: Long
          _tmpCurrentUsage = _stmt.getLong(_columnIndexOfCurrentUsage)
          val _tmpCurrentWifiUsage: Long
          _tmpCurrentWifiUsage = _stmt.getLong(_columnIndexOfCurrentWifiUsage)
          val _tmpCurrentMobileUsage: Long
          _tmpCurrentMobileUsage = _stmt.getLong(_columnIndexOfCurrentMobileUsage)
          val _tmpIsBlocked: Boolean
          val _tmp: Int
          _tmp = _stmt.getLong(_columnIndexOfIsBlocked).toInt()
          _tmpIsBlocked = _tmp != 0
          val _tmpLastResetTime: Long
          _tmpLastResetTime = _stmt.getLong(_columnIndexOfLastResetTime)
          val _tmpWifiDataLimit: Long
          _tmpWifiDataLimit = _stmt.getLong(_columnIndexOfWifiDataLimit)
          val _tmpMobileDataLimit: Long
          _tmpMobileDataLimit = _stmt.getLong(_columnIndexOfMobileDataLimit)
          val _tmpIsWifiBlocked: Boolean
          val _tmp_1: Int
          _tmp_1 = _stmt.getLong(_columnIndexOfIsWifiBlocked).toInt()
          _tmpIsWifiBlocked = _tmp_1 != 0
          val _tmpIsMobileBlocked: Boolean
          val _tmp_2: Int
          _tmp_2 = _stmt.getLong(_columnIndexOfIsMobileBlocked).toInt()
          _tmpIsMobileBlocked = _tmp_2 != 0
          val _tmpIsEnabled: Boolean
          val _tmp_3: Int
          _tmp_3 = _stmt.getLong(_columnIndexOfIsEnabled).toInt()
          _tmpIsEnabled = _tmp_3 != 0
          val _tmpIsAlwaysBlocked: Boolean
          val _tmp_4: Int
          _tmp_4 = _stmt.getLong(_columnIndexOfIsAlwaysBlocked).toInt()
          _tmpIsAlwaysBlocked = _tmp_4 != 0
          _result = AppLimit(_tmpPackageName,_tmpAppName,_tmpDataLimit,_tmpLimitType,_tmpNetworkType,_tmpCurrentUsage,_tmpCurrentWifiUsage,_tmpCurrentMobileUsage,_tmpIsBlocked,_tmpLastResetTime,_tmpWifiDataLimit,_tmpMobileDataLimit,_tmpIsWifiBlocked,_tmpIsMobileBlocked,_tmpIsEnabled,_tmpIsAlwaysBlocked)
        } else {
          _result = null
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public companion object {
    public fun getRequiredConverters(): List<KClass<*>> = emptyList()
  }
}
