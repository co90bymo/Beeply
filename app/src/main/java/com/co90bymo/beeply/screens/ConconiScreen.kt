package com.co90bymo.beeply.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.media.MediaPlayer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController

import com.co90bymo.beeply.R

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

import java.util.UUID

@Composable
fun ConconiScreen(
    modifier: Modifier = Modifier,
    navController: NavController
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Change the starting speed here
    val startKmh = 7.0

    var speedKmh by remember {
        mutableDoubleStateOf(startKmh)
    }

    var distance by remember {
        mutableIntStateOf(0)
    }

    var elapsedSeconds by remember {
        mutableDoubleStateOf(0.0)
    }

    var testRunning by remember {
        mutableStateOf(false)
    }

    var testJob by remember {
        mutableStateOf<Job?>(null)
    }

    // Current 50 m segment
    var segmentElapsedSeconds by remember {
        mutableDoubleStateOf(0.0)
    }

    var segmentDurationSeconds by remember {
        mutableDoubleStateOf(180.0 / startKmh)
    }

    // ---------------------------------------------------------
    // HEART RATE
    // ---------------------------------------------------------

    var heartRate by remember {
        mutableIntStateOf(0)
    }

    var heartRateStatus by remember {
        mutableStateOf("Not connected")
    }

    var bluetoothGatt by remember {
        mutableStateOf<BluetoothGatt?>(null)
    }

    val heartRateServiceUuid = UUID.fromString(
        "0000180D-0000-1000-8000-00805F9B34FB"
    )

    val heartRateMeasurementUuid = UUID.fromString(
        "00002A37-0000-1000-8000-00805F9B34FB"
    )

    val clientCharacteristicConfigUuid = UUID.fromString(
        "00002902-0000-1000-8000-00805F9B34FB"
    )

    fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED

        } else {

            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun parseHeartRate(data: ByteArray): Int {

        if (data.isEmpty()) {
            return 0
        }

        val flags = data[0].toInt() and 0xFF

        // Bit 0:
        // 0 = heart rate is UINT8
        // 1 = heart rate is UINT16
        return if ((flags and 0x01) == 0) {

            if (data.size < 2) {
                0
            } else {
                data[1].toInt() and 0xFF
            }

        } else {

            if (data.size < 3) {
                0
            } else {
                (data[1].toInt() and 0xFF) or
                        ((data[2].toInt() and 0xFF) shl 8)
            }
        }
    }

    val gattCallback = remember {

        object : BluetoothGattCallback() {

            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int
            ) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {

                    heartRateStatus = "Connected"

                    if (
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.discoverServices()
                    }

                } else if (
                    newState ==
                    BluetoothProfile.STATE_DISCONNECTED
                ) {

                    heartRateStatus = "Disconnected"
                    heartRate = 0

                    if (
                        Build.VERSION.SDK_INT <
                        Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        gatt.close()
                    }

                    bluetoothGatt = null
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int
            ) {
                if (status != BluetoothGatt.GATT_SUCCESS) {

                    heartRateStatus =
                        "Service discovery failed"

                    return
                }

                val service =
                    gatt.getService(
                        heartRateServiceUuid
                    )

                if (service == null) {

                    heartRateStatus =
                        "Heart rate service not found"

                    return
                }

                val characteristic =
                    service.getCharacteristic(
                        heartRateMeasurementUuid
                    )

                if (characteristic == null) {

                    heartRateStatus =
                        "Heart rate characteristic not found"

                    return
                }

                if (
                    Build.VERSION.SDK_INT <
                    Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {

                    gatt.setCharacteristicNotification(
                        characteristic,
                        true
                    )

                    val descriptor =
                        characteristic.getDescriptor(
                            clientCharacteristicConfigUuid
                        )

                    if (descriptor != null) {

                        if (
                            Build.VERSION.SDK_INT >=
                            Build.VERSION_CODES.TIRAMISU
                        ) {

                            gatt.writeDescriptor(
                                descriptor,
                                BluetoothGattDescriptor
                                    .ENABLE_NOTIFICATION_VALUE
                            )

                        } else {

                            @Suppress("DEPRECATION")
                            descriptor.value =
                                BluetoothGattDescriptor
                                    .ENABLE_NOTIFICATION_VALUE

                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(
                                descriptor
                            )
                        }
                    }

                    heartRateStatus =
                        "Receiving heart rate"
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (
                    characteristic.uuid ==
                    heartRateMeasurementUuid
                ) {

                    heartRate =
                        parseHeartRate(value)
                }
            }

            @Deprecated(
                "Deprecated Android Bluetooth callback overload. " +
                        "Kept for compatibility with older Android versions."
            )
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (
                    characteristic.uuid ==
                    heartRateMeasurementUuid
                ) {

                    heartRate =
                        parseHeartRate(
                            characteristic.value
                        )
                }
            }
        }
    }

    val scanCallback = remember {

        object : ScanCallback() {

            override fun onScanResult(
                callbackType: Int,
                result: ScanResult
            ) {
                val device = result.device

                heartRateStatus =
                    "Found: ${
                        device.name
                            ?: "Heart Rate Monitor"
                    }"

                if (
                    Build.VERSION.SDK_INT <
                    Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                ) {

                    if (
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_SCAN
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {

                        try {

                            @Suppress("DEPRECATION")
                            val bluetoothAdapter =
                                BluetoothAdapter
                                    .getDefaultAdapter()

                            bluetoothAdapter
                                ?.bluetoothLeScanner
                                ?.stopScan(this)

                        } catch (
                            _: SecurityException
                        ) {
                        }
                    }

                    heartRateStatus =
                        "Connecting..."

                    bluetoothGatt =
                        device.connectGatt(
                            context,
                            false,
                            gattCallback
                        )
                }
            }

            override fun onScanFailed(
                errorCode: Int
            ) {
                heartRateStatus =
                    "Scan failed: $errorCode"
            }
        }
    }

    fun startHeartRateScan() {

        if (!hasBluetoothPermissions()) {

            heartRateStatus =
                "Bluetooth permission required"

            return
        }

        @Suppress("DEPRECATION")
        val bluetoothAdapter =
            BluetoothAdapter.getDefaultAdapter()

        if (bluetoothAdapter == null) {

            heartRateStatus =
                "Bluetooth not available"

            return
        }

        if (!bluetoothAdapter.isEnabled) {

            heartRateStatus =
                "Turn Bluetooth on"

            return
        }

        val scanner: BluetoothLeScanner? =
            bluetoothAdapter.bluetoothLeScanner

        if (scanner == null) {

            heartRateStatus =
                "BLE scanner unavailable"

            return
        }

        heartRateStatus = "Scanning..."

        val filter =
            ScanFilter.Builder()
                .setServiceUuid(
                    ParcelUuid(
                        heartRateServiceUuid
                    )
                )
                .build()

        val settings =
            ScanSettings.Builder()
                .setScanMode(
                    ScanSettings.SCAN_MODE_LOW_LATENCY
                )
                .build()

        try {

            scanner.startScan(
                listOf(filter),
                settings,
                scanCallback
            )

        } catch (_: SecurityException) {

            heartRateStatus =
                "Bluetooth permission denied"
        }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts
                .RequestMultiplePermissions()
        ) { permissions ->

            val granted =
                permissions.values.all { it }

            if (granted) {
                startHeartRateScan()
            } else {
                heartRateStatus =
                    "Bluetooth permission denied"
            }
        }

    fun connectHeartRateMonitor() {

        if (
            Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.S
        ) {

            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            )

        } else {

            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }

    // ---------------------------------------------------------
    // BEEP FUNCTIONS
    // ---------------------------------------------------------

    fun playShortBeep() {

        val player = MediaPlayer.create(
            context,
            R.raw.conconi_beep
        )

        player.setOnCompletionListener {
            it.release()
        }

        player.start()
    }

    suspend fun playLongBeep() {

        playShortBeep()

        delay(200.milliseconds)

        playShortBeep()

        delay(200.milliseconds)

        playShortBeep()
    }

    // ---------------------------------------------------------
    // UI
    // ---------------------------------------------------------

    Box(
        modifier = modifier.fillMaxSize()
    ) {

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp),
            horizontalAlignment =
                Alignment.CenterHorizontally
        ) {

            Text(
                text = "Conconi Test"
            )

            Text(
                text = "Speed: $speedKmh km/h"
            )

            Text(
                text = "Heart Rate: ${
                    if (heartRate > 0) {
                        "$heartRate BPM"
                    } else {
                        "-- BPM"
                    }
                }"
            )

            Text(
                text = "Heart Rate: $heartRateStatus"
            )

            Button(
                onClick = {
                    connectHeartRateMonitor()
                }
            ) {
                Text("Connect Heart Rate")
            }

            Text(
                text = "Distance: $distance m"
            )

            Text(
                text =
                    "Time: ${
                        elapsedSeconds.toInt() / 60
                    }:${
                        (elapsedSeconds.toInt() % 60)
                            .toString()
                            .padStart(2, '0')
                    }"
            )

            val remainingSeconds =
                maxOf(
                    0.0,
                    segmentDurationSeconds -
                            segmentElapsedSeconds
                )

            val targetTime =
                elapsedSeconds + remainingSeconds

            Text(
                text = "Target time: ${
                    targetTime.toInt() / 60
                }:${
                    (targetTime.toInt() % 60)
                        .toString()
                        .padStart(2, '0')
                }"
            )

            Text(
                text =
                    "Remaining: ${
                        remainingSeconds.toInt()
                    } s"
            )

            LinearProgressIndicator(
                progress = {

                    if (segmentDurationSeconds > 0) {

                        (
                                segmentElapsedSeconds /
                                        segmentDurationSeconds
                                )
                            .toFloat()
                            .coerceIn(0f, 1f)

                    } else {
                        0f
                    }
                },
                modifier =
                    Modifier.padding(top = 8.dp)
            )
        }

        Button(
            onClick = {

                if (testRunning) {

                    // Stop the running test
                    testJob?.cancel()
                    testJob = null
                    testRunning = false

                    // Reset everything
                    speedKmh = startKmh
                    distance = 0
                    elapsedSeconds = 0.0
                    segmentElapsedSeconds = 0.0
                    segmentDurationSeconds =
                        180.0 / startKmh

                } else {

                    // Start a new test
                    testJob = scope.launch {

                        speedKmh = startKmh
                        distance = 0
                        elapsedSeconds = 0.0

                        segmentDurationSeconds =
                            180.0 / speedKmh

                        segmentElapsedSeconds = 0.0
                        testRunning = true

                        val startTime =
                            TimeSource.Monotonic.markNow()

                        var segmentStartTime =
                            startTime

                        val stopwatchJob = launch {

                            while (true) {

                                val totalElapsed =
                                    startTime
                                        .elapsedNow()
                                        .inWholeMilliseconds /
                                            1000.0

                                elapsedSeconds =
                                    totalElapsed

                                segmentElapsedSeconds =
                                    segmentStartTime
                                        .elapsedNow()
                                        .inWholeMilliseconds /
                                            1000.0

                                delay(100.milliseconds)
                            }
                        }

                        // Start of test
                        playLongBeep()

                        repeat(100) {

                            segmentDurationSeconds =
                                180.0 / speedKmh

                            segmentElapsedSeconds = 0.0

                            delay(
                                segmentDurationSeconds.seconds
                            )

                            distance += 50

                            if (distance % 200 == 0) {

                                playLongBeep()

                                speedKmh += 0.5

                            } else {

                                playShortBeep()
                            }

                            segmentStartTime =
                                TimeSource.Monotonic.markNow()

                            segmentElapsedSeconds = 0.0
                        }

                        // Test finished naturally
                        stopwatchJob.cancel()

                        elapsedSeconds =
                            startTime
                                .elapsedNow()
                                .inWholeMilliseconds /
                                    1000.0

                        segmentElapsedSeconds =
                            segmentDurationSeconds

                        testRunning = false
                        testJob = null
                    }
                }
            },
            modifier =
                Modifier.align(
                    Alignment.BottomCenter
                )
        ) {

            Text(
                if (testRunning) {
                    "End Test"
                } else {
                    "Start Test"
                }
            )
        }

        Button(
            onClick = {
                navController.popBackStack()
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .wrapContentSize()
        ) {
            Text("Back")
        }
    }
}