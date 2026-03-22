package com.sean.thebackroom

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.sean.thebackroom.databinding.ActivityMainBinding
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var backroomManager: BackroomManager
    private val micFlow = MutableSharedFlow<ByteArray>()
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val guestIds = mutableListOf<String>()

    private val RECORD_AUDIO_REQUEST_CODE = 101

    external fun startAudioEngine()
    external fun writeAudioData(data: FloatArray, numFrames: Int)
    external fun updateEffects(pitch: Float, reverb: Float)
    external fun setSyncOffset(offset: Long)

    companion object {
        init { System.loadLibrary("thebackroom") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        backroomManager = BackroomManager(this)
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, guestIds)
        binding.lvGuests.adapter = adapter

        binding.btnHost.setOnClickListener {
            if (checkAudioPermission()) {
                startAudioEngine()
                backroomManager.startHost(8888, { _, data -> processIncomingAudio(data) }, { list ->
                    runOnUiThread {
                        guestIds.clear()
                        guestIds.addAll(list)
                        adapter.notifyDataSetChanged()
                    }
                })
                startMicCapture(true)
            } else {
                requestAudioPermission()
            }
        }

        binding.btnJoin.setOnClickListener {
            if (checkAudioPermission()) {
                startAudioEngine()
                backroomManager.discoverHosts { ip, port ->
                    backroomManager.connectToHost(ip, port, { data -> processIncomingAudio(data) }, micFlow)
                    scope.launch { while (isActive) { setSyncOffset(backroomManager.masterClockOffset); delay(500) } }
                }
                startMicCapture(false)
            } else {
                requestAudioPermission()
            }
        }

        binding.lvGuests.setOnItemClickListener { _, _, position, _ ->
            val targetId = guestIds[position]
            backroomManager.sendRemoteCommand(targetId, "MUTE_OFF") // Example remote command
        }

        setupSliders()
    }

    private fun checkAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAudioPermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), RECORD_AUDIO_REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RECORD_AUDIO_REQUEST_CODE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Permission granted", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Permission denied", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupSliders() {
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) {
                updateEffects(binding.sbPitch.progress / 50.0f, binding.sbReverb.progress / 100.0f)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        }
        binding.sbPitch.setOnSeekBarChangeListener(listener)
        binding.sbReverb.setOnSeekBarChangeListener(listener)
    }

    private fun startMicCapture(isHost: Boolean) {
        scope.launch {
            if (ActivityCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return@launch
            }
            val bufferSize = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, 44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, bufferSize)
            val audioData = FloatArray(bufferSize / 4)
            recorder.startRecording()
            while (isActive) {
                val read = recorder.read(audioData, 0, audioData.size, AudioRecord.READ_BLOCKING)
                if (read > 0) {
                    val byteBuffer = ByteBuffer.allocate(read * 4).order(ByteOrder.LITTLE_ENDIAN).apply { asFloatBuffer().put(audioData, 0, read) }
                    val bytes = byteBuffer.array()
                    if (isHost) backroomManager.broadcastAudio(bytes) else micFlow.emit(bytes)
                }
            }
        }
    }

    private fun processIncomingAudio(rawData: ByteArray) {
        val floatBuffer = ByteBuffer.wrap(rawData).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val floatArray = FloatArray(floatBuffer.remaining()).apply { floatBuffer.get(this) }
        writeAudioData(floatArray, floatArray.size)
    }
}
