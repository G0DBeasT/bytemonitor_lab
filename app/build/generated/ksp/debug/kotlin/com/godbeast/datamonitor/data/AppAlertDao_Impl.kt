package com.godbeast.datamonitor.`data`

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
public class AppAlertDao_Impl(
  __db: RoomDatabase,
) : AppAlertDao {
  private val __db: RoomDatabase

  private val __insertAdapterOfAppAlert: EntityInsertAdapter<AppAlert>
  init {
    this.__db = __db
    this.__insertAdapterOfAppAlert = object : EntityInsertAdapter<AppAlert>() {
      protected override fun createQuery(): String = "INSERT OR ABORT INTO `app_alerts` (`id`,`timestamp`,`appName`,`packageName`,`rxBytes`,`txBytes`,`speed`,`isMuted`,`alertType`,`limitValue`) VALUES (nullif(?, 0),?,?,?,?,?,?,?,?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: AppAlert) {
        statement.bindLong(1, entity.id.toLong())
        statement.bindLong(2, entity.timestamp)
        val _tmpAppName: String? = entity.appName
        if (_tmpAppName == null) {
          statement.bindNull(3)
        } else {
          statement.bindText(3, _tmpAppName)
        }
        val _tmpPackageName: String? = entity.packageName
        if (_tmpPackageName == null) {
          statement.bindNull(4)
        } else {
          statement.bindText(4, _tmpPackageName)
        }
        statement.bindLong(5, entity.rxBytes)
        statement.bindLong(6, entity.txBytes)
        statement.bindLong(7, entity.speed)
        val _tmp: Int = if (entity.isMuted) 1 else 0
        statement.bindLong(8, _tmp.toLong())
        statement.bindText(9, entity.alertType)
        statement.bindLong(10, entity.limitValue)
      }
    }
  }

  public override suspend fun insert(alert: AppAlert): Unit = performSuspending(__db, false, true) { _connection ->
    __insertAdapterOfAppAlert.insert(_connection, alert)
  }

  public override fun getAllAlerts(): Flow<List<AppAlert>> {
    val _sql: String = "SELECT * FROM app_alerts ORDER BY timestamp DESC"
    return createFlow(__db, false, arrayOf("app_alerts")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _columnIndexOfId: Int = getColumnIndexOrThrow(_stmt, "id")
        val _columnIndexOfTimestamp: Int = getColumnIndexOrThrow(_stmt, "timestamp")
        val _columnIndexOfAppName: Int = getColumnIndexOrThrow(_stmt, "appName")
        val _columnIndexOfPackageName: Int = getColumnIndexOrThrow(_stmt, "packageName")
        val _columnIndexOfRxBytes: Int = getColumnIndexOrThrow(_stmt, "rxBytes")
        val _columnIndexOfTxBytes: Int = getColumnIndexOrThrow(_stmt, "txBytes")
        val _columnIndexOfSpeed: Int = getColumnIndexOrThrow(_stmt, "speed")
        val _columnIndexOfIsMuted: Int = getColumnIndexOrThrow(_stmt, "isMuted")
        val _columnIndexOfAlertType: Int = getColumnIndexOrThrow(_stmt, "alertType")
        val _columnIndexOfLimitValue: Int = getColumnIndexOrThrow(_stmt, "limitValue")
        val _result: MutableList<AppAlert> = mutableListOf()
        while (_stmt.step()) {
          val _item: AppAlert
          val _tmpId: Int
          _tmpId = _stmt.getLong(_columnIndexOfId).toInt()
          val _tmpTimestamp: Long
          _tmpTimestamp = _stmt.getLong(_columnIndexOfTimestamp)
          val _tmpAppName: String?
          if (_stmt.isNull(_columnIndexOfAppName)) {
            _tmpAppName = null
          } else {
            _tmpAppName = _stmt.getText(_columnIndexOfAppName)
          }
          val _tmpPackageName: String?
          if (_stmt.isNull(_columnIndexOfPackageName)) {
            _tmpPackageName = null
          } else {
            _tmpPackageName = _stmt.getText(_columnIndexOfPackageName)
          }
          val _tmpRxBytes: Long
          _tmpRxBytes = _stmt.getLong(_columnIndexOfRxBytes)
          val _tmpTxBytes: Long
          _tmpTxBytes = _stmt.getLong(_columnIndexOfTxBytes)
          val _tmpSpeed: Long
          _tmpSpeed = _stmt.getLong(_columnIndexOfSpeed)
          val _tmpIsMuted: Boolean
          val _tmp: Int
          _tmp = _stmt.getLong(_columnIndexOfIsMuted).toInt()
          _tmpIsMuted = _tmp != 0
          val _tmpAlertType: String
          _tmpAlertType = _stmt.getText(_columnIndexOfAlertType)
          val _tmpLimitValue: Long
          _tmpLimitValue = _stmt.getLong(_columnIndexOfLimitValue)
          _item = AppAlert(_tmpId,_tmpTimestamp,_tmpAppName,_tmpPackageName,_tmpRxBytes,_tmpTxBytes,_tmpSpeed,_tmpIsMuted,_tmpAlertType,_tmpLimitValue)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun updateLastAlertMutedForApp(appName: String, isMuted: Boolean) {
    val _sql: String = "UPDATE app_alerts SET isMuted = ? WHERE id = (SELECT id FROM app_alerts WHERE appName = ? ORDER BY timestamp DESC LIMIT 1)"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        val _tmp: Int = if (isMuted) 1 else 0
        _stmt.bindLong(_argIndex, _tmp.toLong())
        _argIndex = 2
        _stmt.bindText(_argIndex, appName)
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun deleteAll() {
    val _sql: String = "DELETE FROM app_alerts"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public companion object {
    public fun getRequiredConverters(): List<KClass<*>> = emptyList()
  }
}
