package com.controller.multimessenger

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.controller.multimessenger.databinding.ActivityMainBinding
import com.controller.multimessenger.databinding.ItemSlotPanelBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var audioHelper: AudioRouteHelper
    private val slotManagers = mutableListOf<SlotWebViewManager>()
    private val slotBindings = mutableListOf<ItemSlotPanelBinding>()
    private val mainHandler = Handler(Looper.getMainLooper())

    // সফটওয়্যার ভলিউম বুস্ট ধাপ: 1x (বন্ধ) → 2x → 3x → 4x
    private val boostLevels = floatArrayOf(1f, 2f, 3f, 4f)
    private var boostIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // কল চলাকালীন স্ক্রিন বন্ধ হলে মাইক/কল থেমে যেতে পারে
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // ফোনের ভলিউম বাটন সরাসরি কলের ভলিউম কন্ট্রোল করবে
        volumeControlStream = AudioManager.STREAM_VOICE_CALL

        audioHelper = AudioRouteHelper(this)
        requestRequiredPermissions()
        setupFiveSlots()
        setupGlobalControls()
    }

    private fun requestRequiredPermissions() {
        val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) {
            val micIndex = permissions.indexOf(Manifest.permission.RECORD_AUDIO)
            if (micIndex >= 0 && grantResults[micIndex] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "মাইক্রোফোন পারমিশন ছাড়া কলে কথা যাবে না", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "পারমিশন পাওয়া গেছে, স্লটগুলো রিলোড করুন (↻)", Toast.LENGTH_LONG).show()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFiveSlots() {
        val inflater = LayoutInflater.from(this)
        var isolationWarned = false

        for (i in 1..5) {
            val panelBinding = ItemSlotPanelBinding.inflate(inflater, binding.slotsGridContainer, false)
            panelBinding.tvSlotId.text = "ID $i"
            panelBinding.tvSlotStatus.text = "READY"

            val manager = SlotWebViewManager(
                context = this,
                slotIndex = i,
                webView = panelBinding.slotWebView
            ) { slot, status ->
                runOnUiThread {
                    slotBindings[slot - 1].tvSlotStatus.text = status
                }
            }

            if (!manager.isIsolated) {
                panelBinding.tvSlotStatus.text = "SHARED SESSION!"
                if (!isolationWarned) {
                    isolationWarned = true
                    Toast.makeText(
                        this,
                        "সতর্কতা: এই ফোনের WebView আলাদা প্রোফাইল সাপোর্ট করে না, সব স্লট একই লগইন শেয়ার করবে। " +
                            "Android System WebView আপডেট করুন (v126+)।",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }

            // WebView-র ভেতরে স্ক্রল করলে বাইরের ScrollView যেন কেড়ে না নেয়
            panelBinding.slotWebView.setOnTouchListener { v, event ->
                val finished = event.action == MotionEvent.ACTION_UP ||
                    event.action == MotionEvent.ACTION_CANCEL
                v.parent?.requestDisallowInterceptTouchEvent(!finished)
                false
            }

            panelBinding.btnReload.setOnClickListener { manager.reload() }
            panelBinding.btnDeskToggle.setOnClickListener {
                val desk = manager.toggleDesktopMode()
                panelBinding.btnDeskToggle.text = if (desk) "DESK" else "MOB"
            }
            panelBinding.btnManualCall.setOnClickListener {
                audioHelper.enterCallMode()
                manager.triggerJoinOrStartCall()
            }

            slotBindings.add(panelBinding)
            slotManagers.add(manager)
            binding.slotsGridContainer.addView(panelBinding.root)

            mainHandler.postDelayed({
                manager.loadMessenger()
            }, (i - 1) * 250L)
        }
    }

    private fun setupGlobalControls() {
        binding.btnCallAll.setOnClickListener {
            Toast.makeText(this, "5টি আইডি থেকেই কলে কানেক্ট হচ্ছে...", Toast.LENGTH_SHORT).show()
            // স্পিকার রাউট + ভলিউম ম্যাক্স একবারই, কল ট্রিগারের আগে
            audioHelper.enterCallMode()
            slotManagers.forEachIndexed { index, manager ->
                mainHandler.postDelayed({
                    manager.triggerJoinOrStartCall()
                }, index * 50L)
            }
        }

        binding.btnEndAll.setOnClickListener {
            Toast.makeText(this, "সব কল কাটা হচ্ছে...", Toast.LENGTH_SHORT).show()
            slotManagers.forEach { it.triggerEndCall() }
            audioHelper.resetAudio()
        }

        binding.btnSpeaker.setOnClickListener {
            val speakerActive = audioHelper.toggleSpeaker()
            binding.btnSpeaker.text = if (speakerActive) "SPEAKER: ON" else "EARPIECE"
        }

        binding.btnVolUp.setOnClickListener {
            val pct = audioHelper.stepVolume(up = true)
            Toast.makeText(this, "ভলিউম: $pct%", Toast.LENGTH_SHORT).show()
        }
        binding.btnVolDown.setOnClickListener {
            val pct = audioHelper.stepVolume(up = false)
            Toast.makeText(this, "ভলিউম: $pct%", Toast.LENGTH_SHORT).show()
        }
        binding.btnVolDown.setOnLongClickListener {
            audioHelper.maximizeVolume()
            Toast.makeText(this, "ভলিউম ম্যাক্স: ${audioHelper.volumePercent()}%", Toast.LENGTH_SHORT).show()
            true
        }

        binding.btnBoost.setOnClickListener {
            boostIndex = (boostIndex + 1) % boostLevels.size
            val gain = boostLevels[boostIndex]
            slotManagers.forEach { it.setBoost(gain) }
            binding.btnBoost.text = "BOOST: ${gain.toInt()}x"
        }

        binding.btnAutoSync.setOnClickListener {
            // যে স্লটে কল চলছে সেটা রিলোড করলে কল কেটে যাবে, তাই বাদ
            var skipped = 0
            slotManagers.forEach {
                if (it.isInCall) {
                    skipped++
                } else {
                    it.clearCacheLight()
                    it.reload()
                }
            }
            val msg = if (skipped > 0) "কলে থাকা $skipped টি স্লট বাদ দিয়ে বাকিগুলো সিঙ্ক হয়েছে"
            else "সব স্লট সিঙ্ক ও অপ্টিমাইজ করা হয়েছে"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        audioHelper.resetAudio()
        slotBindings.forEach {
            val wv = it.slotWebView
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        super.onDestroy()
    }
}
