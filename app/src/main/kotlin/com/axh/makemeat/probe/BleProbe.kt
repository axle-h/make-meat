package com.axh.makemeat.probe

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.axh.makemeat.core.Protocol
import java.util.UUID
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Finds the box by name, subscribes to its readings and keeps reconnecting until stopped.
 *
 * It never writes a value to the probe. The one write is the standard Bluetooth descriptor that turns
 * notifications on, which tools/probe.py also does. Everything here runs on the main thread.
 */
@SuppressLint("MissingPermission") // Checked in begin(), which every path goes through.
class BleProbe(private val context: Context) : ProbeSource {
  override val link = MutableStateFlow(Link.STOPPED)
  override val notifications = MutableSharedFlow<Notification>(extraBufferCapacity = 256)
  override val rssi = MutableStateFlow<Int?>(null)

  private val handler = Handler(Looper.getMainLooper())
  private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java).adapter
  private var wanted = false
  private var scanning = false
  private var gatt: BluetoothGatt? = null
  /** The box seen last. Android can wait for a known device to return without scanning. */
  private var known: BluetoothDevice? = null

  private val bluetoothSwitch = object : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
      when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0)) {
        BluetoothAdapter.STATE_ON -> begin()
        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> { drop(); link.value = Link.BLUETOOTH_OFF }
      }
    }
  }

  override fun start() {
    handler.post {
      if (!wanted) {
        wanted = true
        context.registerReceiver(bluetoothSwitch, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        begin()
      } else if (link.value == Link.NO_PERMISSION) begin()
    }
  }

  override fun stop() {
    handler.post {
      if (!wanted) return@post
      wanted = false
      context.unregisterReceiver(bluetoothSwitch)
      drop()
      link.value = Link.STOPPED
    }
  }

  private fun begin() {
    drop()
    if (!wanted) return
    val allowed = listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
      .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    when {
      !allowed -> link.value = Link.NO_PERMISSION
      adapter?.isEnabled != true -> link.value = Link.BLUETOOTH_OFF
      else -> known?.let { connect(it, wait = true) } ?: scan()
    }
  }

  private fun scan() {
    val scanner = adapter?.bluetoothLeScanner ?: return retry(5_000)
    link.value = Link.SEARCHING
    scanning = true
    scanner.startScan(
      listOf(ScanFilter.Builder().setDeviceName(Protocol.DEVICE_NAME).build()),
      ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
      scanCallback,
    )
    // Android slows down scans that run for a long time, so start again now and then.
    retry(SCAN_MS)
  }

  private val scanCallback = object : ScanCallback() {
    override fun onScanResult(type: Int, result: ScanResult) {
      if (!scanning || gatt != null) return
      stopScan()
      known = result.device
      connect(result.device, wait = false)
    }

    override fun onScanFailed(code: Int) {
      Log.w(TAG, "Scan failed: $code")
      scanning = false
      retry(10_000)
    }
  }

  private fun connect(device: BluetoothDevice, wait: Boolean) {
    link.value = Link.CONNECTING
    gatt = device.connectGatt(context, wait, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler)
    handler.removeCallbacksAndMessages(RETRY)
    handler.postDelayed({
      // It has not come back, so forget it and look from scratch.
      known = null
      begin()
    }, RETRY, if (wait) WAIT_MS else CONNECT_MS)
  }

  private val callback = object : BluetoothGattCallback() {
    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
      if (g !== gatt) return
      if (state == BluetoothProfile.STATE_CONNECTED) {
        // The retry timer keeps running until readings are on. From here a stuck setup should fail quickly.
        handler.removeCallbacksAndMessages(RETRY)
        retry(CONNECT_MS)
        g.discoverServices()
      } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
        Log.i(TAG, "Disconnected: $status")
        link.value = Link.CONNECTING
        closeGatt()
        retry(1_000)
      }
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
      if (g !== gatt) return
      val readings = g.getService(UUID.fromString(Protocol.SERVICE))?.getCharacteristic(UUID.fromString(Protocol.NOTIFY))
      val switch = readings?.getDescriptor(NOTIFICATION_SWITCH)
      if (switch == null) {
        Log.w(TAG, "No readings service (status $status)")
        return
      }
      g.setCharacteristicNotification(readings, true)
      g.writeDescriptor(switch, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
    }

    override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
      if (g !== gatt || status != BluetoothGatt.GATT_SUCCESS) return
      handler.removeCallbacksAndMessages(RETRY)
      link.value = Link.CONNECTED
      pollSignal(g)
    }

    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
      if (g === gatt) notifications.tryEmit(Notification(c.uuid.toString(), value.toHexString()))
    }

    override fun onReadRemoteRssi(g: BluetoothGatt, value: Int, status: Int) {
      if (g === gatt && status == BluetoothGatt.GATT_SUCCESS) rssi.value = value
    }
  }

  private fun pollSignal(g: BluetoothGatt) {
    if (g !== gatt) return
    g.readRemoteRssi()
    handler.postDelayed({ pollSignal(g) }, 60_000)
  }

  private fun retry(delay: Long) {
    handler.removeCallbacksAndMessages(RETRY)
    handler.postDelayed({ begin() }, RETRY, delay)
  }

  private fun stopScan() {
    if (scanning && adapter?.isEnabled == true) runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    scanning = false
  }

  private fun closeGatt() {
    runCatching { gatt?.disconnect(); gatt?.close() }
    gatt = null
    rssi.value = null
  }

  private fun drop() {
    handler.removeCallbacksAndMessages(RETRY)
    stopScan()
    closeGatt()
  }

  private companion object {
    const val TAG = "MAKEmeat"
    val RETRY = Any()
    val NOTIFICATION_SWITCH: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val SCAN_MS = 60_000L
    const val CONNECT_MS = 20_000L
    const val WAIT_MS = 90_000L
  }
}
