package dev.cyrinux.ha360

import android.app.Activity
import android.content.Intent
import android.hardware.SensorManager
import android.hardware.usb.UsbDevice
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import dev.cyrinux.ha360.gl.GravityLeveler
import dev.cyrinux.ha360.gl.PanoRenderer
import dev.cyrinux.ha360.gl.PanoTouch
import dev.cyrinux.ha360.media.Gallery
import dev.cyrinux.ha360.usb.CameraInfo
import dev.cyrinux.ha360.usb.Protocol.LiveRes
import java.io.IOException
import java.util.concurrent.Executors

class MainActivity : Activity(), CameraSession.Listener {

    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: PanoRenderer
    private lateinit var usb: UsbAccess
    private lateinit var gate: View
    private lateinit var gateMsg: TextView
    private lateinit var connectBtn: Button
    private lateinit var status: TextView
    private lateinit var controls: View
    private lateinit var resBtn: Button
    private lateinit var modeBtn: Button
    private lateinit var levelBtn: Button
    private lateinit var leveler: GravityLeveler

    @Volatile private var surface: Surface? = null
    private var session: CameraSession? = null
    private var pendingDevice: UsbDevice? = null
    private var res = LiveRes.R1920
    private var info: CameraInfo? = null
    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bindViews()

        renderer = PanoRenderer(glView) { s -> runOnUiThread { onSurfaceReady(s) } }
        glView.setEGLContextClientVersion(2)
        glView.preserveEGLContextOnPause = true
        glView.setRenderer(renderer)
        glView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        PanoTouch(glView, renderer).attach()
        leveler = GravityLeveler(getSystemService(SensorManager::class.java), renderer, glView)
        levelBtn.visibility = if (leveler.available) View.VISIBLE else View.GONE

        usb = UsbAccess(this, ::onPermission, { showGate(getString(R.string.denied)) }, ::onUnplugged)
        usb.register()
        connectBtn.setOnClickListener { connect(usb.findCamera()) }
        resBtn.setOnClickListener { cycleResolution() }
        modeBtn.setOnClickListener { cycleProjection() }
        levelBtn.setOnClickListener { toggleLevel() }
        findViewById<ImageButton>(R.id.shot).setOnClickListener { savePhoto() }
        findViewById<Button>(R.id.power).setOnClickListener { powerOff() }

        connect(usb.findCamera())
    }

    private fun bindViews() {
        glView = findViewById(R.id.view)
        gate = findViewById(R.id.gate)
        gateMsg = findViewById(R.id.gate_msg)
        connectBtn = findViewById(R.id.connect)
        status = findViewById(R.id.status)
        controls = findViewById(R.id.controls)
        resBtn = findViewById(R.id.res)
        modeBtn = findViewById(R.id.mode)
        levelBtn = findViewById(R.id.level)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (session == null) connect(usb.findCamera())
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
        leveler.start()
    }

    override fun onPause() {
        leveler.stop()
        glView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        session?.stop()
        session = null
        usb.unregister()
        glView.queueEvent { renderer.release() }
        io.shutdown()
        super.onDestroy()
    }

    // --- connection ------------------------------------------------------

    private fun connect(device: UsbDevice?) {
        if (device == null) {
            showGate(getString(R.string.not_found))
            return
        }
        connectBtn.isEnabled = false
        usb.request(device)
    }

    private fun onPermission(device: UsbDevice) {
        pendingDevice = device
        startSessionIfReady()
    }

    private fun onSurfaceReady(s: Surface) {
        surface = s
        // GL context recreated: restart live view on the new decoder surface.
        session?.let {
            it.stop()
            session = null
            pendingDevice = usb.findCamera()
        }
        startSessionIfReady()
    }

    private fun startSessionIfReady() {
        val device = pendingDevice ?: return
        val s = surface ?: return
        if (session != null) return
        pendingDevice = null
        session = CameraSession(usb.manager, device, s, res, this).also { it.start() }
    }

    private fun onUnplugged() {
        session?.stop()
        session = null
        showGate(getString(R.string.unplugged))
    }

    private fun powerOff() {
        session?.stop(powerOff = true)
        session = null
        showGate(getString(R.string.powered_off))
    }

    // --- controls --------------------------------------------------------

    private fun cycleResolution() {
        val all = LiveRes.entries
        res = all[(all.indexOf(res) + 1) % all.size]
        resBtn.text = res.label
        session?.switchResolution(res)
    }

    /** Cycle 360° → little planet → crystal ball → flat; the button names the current one. */
    private fun cycleProjection() {
        val next = renderer.state.projection.next()
        renderer.state = renderer.state.projected(next)
        modeBtn.text = next.label
        glView.requestRender()
    }

    private fun toggleLevel() {
        leveler.enabled = !leveler.enabled
        levelBtn.alpha = if (leveler.enabled) 1f else 0.45f
    }

    private fun savePhoto() {
        renderer.snapshot(res.width, res.height) { bmp ->
            if (bmp == null) {
                runOnUiThread { toast(getString(R.string.no_frame)) }
                return@snapshot
            }
            io.execute {
                val msg = try {
                    getString(R.string.saved, Gallery.savePano(this, bmp))
                } catch (e: IOException) {
                    getString(R.string.save_failed, e.message)
                } finally {
                    bmp.recycle()
                }
                runOnUiThread { toast(msg) }
            }
        }
    }

    // --- session callbacks (worker thread) -------------------------------

    override fun onStep(text: String) = runOnUiThread {
        gateMsg.text = getString(R.string.waking, text)
    }

    override fun onLive(info: CameraInfo, res: LiveRes) = runOnUiThread {
        this.info = info
        gate.visibility = View.GONE
        controls.visibility = View.VISIBLE
        status.visibility = View.VISIBLE
        resBtn.text = res.label
        status.text = "${info.model} · fw ${info.firmware}"
    }

    override fun onStats(fps: Int, warm: Boolean) = runOnUiThread {
        val model = info?.model ?: getString(R.string.app_name)
        status.text = "$model · ${res.label} · $fps fps${if (warm) " · warm" else ""}"
    }

    override fun onStopped(error: String?) = runOnUiThread {
        if (error != null) {
            session = null
            showGate(getString(R.string.lost, error))
        }
    }

    private fun showGate(msg: String) {
        gateMsg.text = msg
        gate.visibility = View.VISIBLE
        controls.visibility = View.GONE
        status.visibility = View.GONE
        connectBtn.isEnabled = true
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
