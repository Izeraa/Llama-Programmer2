package org.wayland.llamaprogrammer

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.wayland.commoncore.LlamaServerContract
import org.wayland.commoncore.ModelCatalog
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

class LlamaProgrammerActivity : AppCompatActivity() {

    companion object {
        private const val LLAMAFILE_VERSION = LlamaServerContract.LLAMAFILE_VERSION
        private const val LLAMAFILE_BASE_URL = LlamaServerContract.LLAMAFILE_BASE_URL
        private const val TERMUX_PACKAGE = "com.termux"
        private const val TERMUX_SERVICE = "com.termux.app.RunCommandService"
        private const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"
        private const val REQUEST_TERMUX_PERMISSION = 9001
        private const val REQUEST_STORAGE_PERMISSION = 9002
        private const val REQUEST_NOTIFICATION_PERMISSION = 9003
    }

    private val qwenPresets = ModelCatalog.qwenPresets
    private val hardwareOptions = ModelCatalog.hardwareOptions
    private val perfOptions = ModelCatalog.perfOptions
    // Somente modos nativos de máxima velocidade (sem PRoot/ptrace)
    private val nativeRunModes = ModelCatalog.runModeOptions.filter { it.mode != "ubuntu_container" }

    private lateinit var appRootDir: File
    private lateinit var brainsDir: File
    private lateinit var modelsDir: File

    private lateinit var storagePathText: TextView
    private lateinit var btnGrantStorage: Button
    private lateinit var backgroundStatusText: TextView
    private lateinit var btnToggleWakeLock: Button
    private lateinit var btnBatteryExempt: Button
    private lateinit var topExposeLanCheck: CheckBox
    private lateinit var topServerPortInput: EditText
    private lateinit var btnTopExposeLan: Button
    private lateinit var topLanStatusText: TextView

    private lateinit var downloadedLlmsContainer: LinearLayout
    private lateinit var selectedDownloadedText: TextView
    private lateinit var detectedEndpointText: TextView
    private lateinit var btnStartServer: Button
    private lateinit var btnOpenBrowser: Button
    private lateinit var serverLogText: TextView

    private lateinit var brainUrlInput: EditText
    private lateinit var brainWebUrlInput: EditText
    private lateinit var brainStatusText: TextView
    private lateinit var brainProgress: ProgressBar

    private lateinit var termuxStatusText: TextView
    private lateinit var termuxCommandInput: EditText
    private lateinit var termuxOutputText: TextView
    private lateinit var threadsSpinner: Spinner
    private lateinit var ctxSizeInput: EditText
    private lateinit var mlockCheck: CheckBox
    private lateinit var noMmapCheck: CheckBox
    private lateinit var tuningPreviewText: TextView

    private var selectedPresetIndex = 0
    private var selectedHardwareIndex = 0
    private var selectedPerfIndex = 0
    private var selectedRunModeIndex = 0
    private var customThreadsCount = 2
    private var customCtxSize = 1024
    private var useMlock = false
    private var useNoMmap = false
    private var syncingTuningControls = false
    private var exposeLan = false
    private var serverPort = LlamaServerContract.DEFAULT_PORT
    private var syncingLanControls = false
    private var detectedLlamafilePort: Int? = null
    private var lastAutoDetectedUrl: String = ""
    private var selectedDownloadedFile: File? = null
    private var pendingTermuxCmd: String? = null

    private val openModelDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) importLocalModelDocument(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        initStorageDirectories()
        LlamaProgrammerService.ensureRunning(this)
        requestBackgroundNotificationIfNeeded()

        setContentView(buildHomeUi())
        refreshStorageBanner()
        refreshBackgroundBanner()
        refreshDownloadedLlms()
        refreshTermuxStatus()
        refreshDetectedEndpointAsync(showToast = false)
    }

    override fun onResume() {
        super.onResume()
        initStorageDirectories()
        LlamaProgrammerService.ensureRunning(this)
        if (::storagePathText.isInitialized) refreshStorageBanner()
        if (::backgroundStatusText.isInitialized) refreshBackgroundBanner()
        refreshDetectedEndpointAsync(showToast = false)
        if (::downloadedLlmsContainer.isInitialized) refreshDownloadedLlms()
        if (::brainStatusText.isInitialized && brainProgress.visibility != View.VISIBLE) {
            brainStatusText.text = getSavedBrainsSummary()
        }
        if (::termuxStatusText.isInitialized) refreshTermuxStatus()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Mantém LlamaProgrammerService + servidor .llamafile vivos em segundo plano.
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_TERMUX_PERMISSION) {
            refreshTermuxStatus()
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                val cmd = pendingTermuxCmd
                pendingTermuxCmd = null
                if (!cmd.isNullOrBlank()) {
                    dispatchTermuxRunCommand(cmd)
                }
            } else {
                showTermuxPermissionHelpDialog(pendingTermuxCmd ?: buildTermuxSetupAndRunCommand())
            }
        } else if (requestCode == REQUEST_STORAGE_PERMISSION) {
            initStorageDirectories()
            if (::storagePathText.isInitialized) refreshStorageBanner()
            if (::downloadedLlmsContainer.isInitialized) refreshDownloadedLlms()
            if (::brainStatusText.isInitialized) brainStatusText.text = getSavedBrainsSummary()
        }
    }

    private fun hasSharedStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun resolveAppRootDir(): File {
        if (hasSharedStoragePermission()) {
            val extRoot = Environment.getExternalStorageDirectory()
            if (extRoot != null) {
                val candidate = File(extRoot, "LlamaProgrammer")
                if ((candidate.exists() || candidate.mkdirs()) && candidate.canWrite()) {
                    return candidate
                }
            }
        }
        val appExt = getExternalFilesDir(null)
        if (appExt != null) {
            val fallbackExt = File(appExt, "LlamaProgrammer")
            if (fallbackExt.exists() || fallbackExt.mkdirs()) {
                return fallbackExt
            }
        }
        return File(filesDir, "LlamaProgrammer").apply { mkdirs() }
    }

    private fun initStorageDirectories() {
        appRootDir = resolveAppRootDir()
        brainsDir = File(appRootDir, ".brains").apply { mkdirs() }
        modelsDir = File(brainsDir, "models").apply { mkdirs() }
    }

    private fun refreshStorageBanner() {
        val usingSharedRoot = appRootDir.absolutePath.endsWith("/LlamaProgrammer") &&
            !appRootDir.absolutePath.contains("/Android/data/") &&
            !appRootDir.absolutePath.contains("/data/user/")
        if (usingSharedRoot) {
            storagePathText.text = "Pasta raiz ativa: ${appRootDir.absolutePath}"
            btnGrantStorage.visibility = View.GONE
        } else {
            storagePathText.text =
                "Pasta temporária: ${appRootDir.absolutePath}\nLibere acesso para salvar direto em /storage/emulated/0/LlamaProgrammer"
            btnGrantStorage.visibility = View.VISIBLE
        }
    }

    private fun requestSharedStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    Toast.makeText(
                        this,
                        "Abra Configurações > Apps > Llama Programmer > Acesso a todos os arquivos.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                REQUEST_STORAGE_PERMISSION
            )
        }
    }

    private fun requestBackgroundNotificationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_NOTIFICATION_PERMISSION
                )
            }
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        return try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(packageName)
        } catch (_: Exception) {
            false
        }
    }

    private fun requestIgnoreBatteryOptimization() {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "Abra Configurações > Apps > Llama Programmer > Bateria > Sem restrições.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun refreshBackgroundBanner() {
        val daemon = if (LlamaProgrammerService.isServiceRunning) "2º Plano ATIVO" else "Iniciando 2º plano..."
        val wl = if (LlamaProgrammerService.isWakeLockHeld) "WakeLock ON" else "WakeLock OFF"
        val srv = if (LlamaProgrammerService.isServerRunning) " · servidor rodando (:${LlamaProgrammerService.serverPort})" else " · Pronto para :$serverPort"
        val lan = if (LlamaProgrammerService.isForwarderRunning) " · LAN EXPOSTA :${LlamaProgrammerService.forwarderPublicPort}" else ""
        val bat = if (isIgnoringBatteryOptimizations()) "Bateria: Sem restrições ✓" else "Bateria: Toque para liberar"
        backgroundStatusText.text = "$daemon · $wl$srv$lan\n$bat (execução nativa ARM64 sem PRoot)"
        btnToggleWakeLock.text = if (LlamaProgrammerService.isWakeLockHeld) "WakeLock: ATIVO" else "Ativar WakeLock"
        btnBatteryExempt.visibility = if (isIgnoringBatteryOptimizations()) View.GONE else View.VISIBLE
        if (::btnTopExposeLan.isInitialized) {
            if (LlamaProgrammerService.isForwarderRunning) {
                btnTopExposeLan.text = "Fechar Rede :${LlamaProgrammerService.forwarderPublicPort}"
                btnTopExposeLan.background = buttonDrawable("#DC2626")
            } else {
                btnTopExposeLan.text = "Expor na Rede"
                btnTopExposeLan.background = buttonDrawable("#2563EB")
            }
        }
        if (::serverLogText.isInitialized) {
            val log = LlamaProgrammerService.recentLog.trim()
            serverLogText.text = if (log.isNotEmpty()) {
                log.lines().takeLast(8).joinToString("\n")
            } else if (LlamaProgrammerService.isServerRunning) {
                "Servidor ativo: ${LlamaProgrammerService.activeServerLabel} (:${LlamaProgrammerService.serverPort})"
            } else {
                "Servidor parado. Selecione um modelo abaixo para iniciar em velocidade nativa."
            }
        }
        if (::topLanStatusText.isInitialized) {
            refreshLanStatus()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun cardDrawable(bgHex: String = "#1E293B", borderHex: String = "#334155"): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            setStroke(dp(1), Color.parseColor(borderHex))
            cornerRadius = dp(12).toFloat()
        }
    }

    private fun buttonDrawable(bgHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(8).toFloat()
        }
    }

    private fun styleInput(edit: EditText, hintText: String) {
        edit.hint = hintText
        edit.setHintTextColor(Color.parseColor("#64748B"))
        edit.setTextColor(Color.parseColor("#F8FAFC"))
        edit.textSize = 13f
        edit.setPadding(dp(12), dp(10), dp(12), dp(10))
        edit.background = cardDrawable("#0F172A", "#334155")
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable()
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(16)
            }
        }
    }

    private fun makeSectionTitle(title: String, subtitle: String? = null): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@LlamaProgrammerActivity).apply {
                text = title
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
            })
            if (subtitle != null) {
                addView(TextView(this@LlamaProgrammerActivity).apply {
                    text = subtitle
                    setTextColor(Color.parseColor("#94A3B8"))
                    textSize = 12f
                    setPadding(0, dp(2), 0, dp(10))
                })
            }
        }
    }

    private fun buildHomeUi(): View {
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F172A"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(36))
        }

        // Header com logo do app
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val logoView = ImageView(this).apply {
            setImageResource(R.drawable.ic_app_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = cardDrawable("#1E293B", "#475569")
            clipToOutline = true
            contentDescription = "Logo do Llama Programmer"
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                marginEnd = dp(12)
            }
        }
        val headerTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTextCol.addView(TextView(this).apply {
            text = "Llama Programmer"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
        })
        headerTextCol.addView(TextView(this).apply {
            text = "llamafile · modelos locais · execução nativa ARM64 (sem PRoot) · LAN & Grifo Agent"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(0, dp(3), 0, 0)
        })
        headerRow.addView(logoView)
        headerRow.addView(headerTextCol)
        root.addView(headerRow)

        // Storage path indicator
        val storageCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable("#0F172A", "#334155")
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        storagePathText = TextView(this).apply {
            text = "Pasta: ${appRootDir.absolutePath}"
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        storageCard.addView(storagePathText)
        btnGrantStorage = Button(this).apply {
            text = "Liberar Pasta /LlamaProgrammer na Raiz"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#2563EB")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply { topMargin = dp(8) }
            setOnClickListener { requestSharedStoragePermission() }
        }
        storageCard.addView(btnGrantStorage)
        root.addView(storageCard)

        // Background persistence indicator + LAN Forwarder
        val bgCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable("#0F172A", "#059669")
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        backgroundStatusText = TextView(this).apply {
            text = "2º Plano Estilo Termux: WakeLock ATIVO · Servidor não desliga ao minimizar"
            setTextColor(Color.parseColor("#6EE7B7"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        bgCard.addView(backgroundStatusText)

        val bgRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        btnToggleWakeLock = Button(this).apply {
            text = "WakeLock: ATIVO"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#059669")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            setOnClickListener {
                LlamaProgrammerService.toggleWakeLock(this@LlamaProgrammerActivity)
                backgroundStatusText.postDelayed({ refreshBackgroundBanner() }, 180)
            }
        }
        btnBatteryExempt = Button(this).apply {
            text = "Sem Restrição Bateria"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#D97706")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { requestIgnoreBatteryOptimization() }
        }
        val btnExitDaemon = Button(this).apply {
            text = "Parar 2º Plano"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#475569")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener {
                LlamaProgrammerService.exitBackgroundSession(this@LlamaProgrammerActivity)
                Toast.makeText(this@LlamaProgrammerActivity, "Sessão em segundo plano encerrada.", Toast.LENGTH_SHORT).show()
                backgroundStatusText.postDelayed({ refreshBackgroundBanner() }, 200)
            }
        }
        bgRow.addView(btnToggleWakeLock)
        bgRow.addView(btnBatteryExempt)
        bgRow.addView(btnExitDaemon)
        bgCard.addView(bgRow)

        val bgRowLanCheck = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        topExposeLanCheck = CheckBox(this).apply {
            text = "Expor na rede (0.0.0.0)"
            isChecked = exposeLan
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            setOnCheckedChangeListener { _, checked ->
                if (!syncingLanControls) setExposeLanChecked(checked)
            }
        }
        topServerPortInput = EditText(this).apply {
            styleInput(this, "8080")
            setText(serverPort.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(36)).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!syncingLanControls) {
                        val parsed = s?.toString()?.trim()?.toIntOrNull()
                        if (parsed != null && parsed in 1024..65535) {
                            serverPort = parsed
                        }
                        refreshLanStatus()
                    }
                }
            })
        }
        btnTopExposeLan = Button(this).apply {
            text = "Expor na Rede"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#2563EB")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener { toggleLanPortForwarder() }
        }
        bgRowLanCheck.addView(topExposeLanCheck)
        bgRowLanCheck.addView(topServerPortInput)
        bgRowLanCheck.addView(btnTopExposeLan)
        bgCard.addView(bgRowLanCheck)

        topLanStatusText = TextView(this).apply {
            text = "Rede LAN: porta :$serverPort"
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(4), 0, 0)
        }
        bgCard.addView(topLanStatusText)

        val bgRowStop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val btnKillTermuxServer = Button(this).apply {
            text = "pkill -f llama-server"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#DC2626")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { killTermuxLlamaServer() }
        }
        val btnTopInstallTools = Button(this).apply {
            text = "Instalar llama-server (Termux)"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#0F766E")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener { installTermuxLlamaServer() }
        }
        bgRowStop.addView(btnKillTermuxServer)
        bgRowStop.addView(btnTopInstallTools)
        bgCard.addView(bgRowStop)

        root.addView(bgCard)

        // 1. INICIAR LLAMAFILE BAIXADOS + EXPOR NA REDE
        val execCard = makeCard()
        execCard.addView(
            makeSectionTitle(
                "1. Iniciar os .llamafile Baixados e Expor na Rede",
                "Selecione um modelo em LlamaProgrammer/.brains (ou importe um arquivo do aparelho) e execute nativamente em 2º plano."
            )
        )

        selectedDownloadedText = TextView(this).apply {
            text = "LLM ativo: verificando .brains..."
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, 0, dp(6))
        }
        execCard.addView(selectedDownloadedText)

        downloadedLlmsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        execCard.addView(downloadedLlmsContainer)

        val localFileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val btnPickLocalFile = Button(this).apply {
            text = "Importar .llamafile / .gguf"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#2563EB")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { openModelDocument.launch(arrayOf("*/*")) }
        }
        val btnRefreshLlms = Button(this).apply {
            text = "Atualizar Lista"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#334155")
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener { refreshDownloadedLlms() }
        }
        localFileRow.addView(btnPickLocalFile)
        localFileRow.addView(btnRefreshLlms)
        execCard.addView(localFileRow)

        execCard.addView(
            makeSectionTitle(
                "Execução Nativa (Sem PRoot · Velocidade Máxima)",
                "Escolha o modo nativo, hardware e desempenho para subir o servidor HTTP."
            )
        )

        val runModeSpinner = Spinner(this).apply {
            background = cardDrawable("#0F172A", "#4F46E5")
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        runModeSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            nativeRunModes.map { it.label }
        )
        runModeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedRunModeIndex = pos
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        execCard.addView(runModeSpinner)

        val hwSpinner = Spinner(this).apply {
            background = cardDrawable("#0F172A", "#334155")
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        hwSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            hardwareOptions.map { it.label }
        )
        hwSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedHardwareIndex = pos
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        execCard.addView(hwSpinner)

        val perfSpinner = Spinner(this).apply {
            background = cardDrawable("#0F172A", "#334155")
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        perfSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            perfOptions.map { it.label }
        )
        var perfInitSkipped = false
        perfSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedPerfIndex = pos
                if (!perfInitSkipped) {
                    perfInitSkipped = true
                    return
                }
                val total = max(2, Runtime.getRuntime().availableProcessors()).coerceIn(1, 20)
                val perf = perfOptions.getOrNull(pos) ?: perfOptions[0]
                val presetThreads = when (perf.mode) {
                    "eco" -> 1
                    "balanced" -> max(1, total / 2)
                    else -> total
                }.coerceIn(1, 20)
                syncingTuningControls = true
                customThreadsCount = presetThreads
                customCtxSize = perf.contextSize
                if (::threadsSpinner.isInitialized) threadsSpinner.setSelection(presetThreads - 1)
                if (::ctxSizeInput.isInitialized) ctxSizeInput.setText(perf.contextSize.toString())
                syncingTuningControls = false
                refreshTuningPreview()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        execCard.addView(perfSpinner)

        // Parâmetros manuais: --threads (1..20), --ctx-size, --mlock e --no-mmap
        val tuningNumRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val threadsCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        threadsCol.addView(TextView(this).apply {
            text = "Threads (--threads 1..20)"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11f
            setPadding(0, 0, 0, dp(4))
        })
        threadsSpinner = Spinner(this).apply {
            background = cardDrawable("#0F172A", "#334155")
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val threadChoices = (1..20).map { n -> "$n ${if (n == 1) "thread" else "threads"}" }
        threadsSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            threadChoices
        )
        threadsSpinner.setSelection((customThreadsCount - 1).coerceIn(0, 19))
        threadsSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (!syncingTuningControls) {
                    customThreadsCount = (pos + 1).coerceIn(1, 20)
                    refreshTuningPreview()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        threadsCol.addView(threadsSpinner)
        tuningNumRow.addView(threadsCol)

        val ctxCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        ctxCol.addView(TextView(this).apply {
            text = "Contexto (--ctx-size)"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11f
            setPadding(0, 0, 0, dp(4))
        })
        ctxSizeInput = EditText(this).apply {
            styleInput(this, "1024")
            setText(customCtxSize.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 12f
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!syncingTuningControls) {
                        val parsed = s?.toString()?.trim()?.toIntOrNull()
                        if (parsed != null && parsed in 256..32768) {
                            customCtxSize = parsed
                        }
                        refreshTuningPreview()
                    }
                }
            })
        }
        ctxCol.addView(ctxSizeInput)
        tuningNumRow.addView(ctxCol)
        execCard.addView(tuningNumRow)

        noMmapCheck = CheckBox(this).apply {
            text = "--no-mmap (Leitura direta estável sem FUSE mmap)"
            isChecked = useNoMmap
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            setOnCheckedChangeListener { _, checked ->
                useNoMmap = checked
                refreshTuningPreview()
            }
        }
        execCard.addView(noMmapCheck)

        mlockCheck = CheckBox(this).apply {
            text = "--mlock (Travar modelo na RAM física, evita swap)"
            isChecked = useMlock
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
            setOnCheckedChangeListener { _, checked ->
                useMlock = checked
                refreshTuningPreview()
            }
        }
        execCard.addView(mlockCheck)

        tuningPreviewText = TextView(this).apply {
            text = "Flags extras: ${buildCliFlagsSuffix()}"
            setTextColor(Color.parseColor("#93C5FD"))
            setBackgroundColor(Color.parseColor("#020617"))
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        execCard.addView(tuningPreviewText)

        val brainRowExec = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        btnStartServer = Button(this).apply {
            text = "Executar Selecionado (:8080)"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#7C3AED")
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { startLlamafileServer() }
        }
        val btnStopServerOnly = Button(this).apply {
            text = "Parar Servidor"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#DC2626")
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnClickListener {
                LlamaProgrammerService.stopServerOnly(this@LlamaProgrammerActivity)
                refreshBackgroundBanner()
                refreshDetectedEndpointAsync(showToast = false)
            }
        }
        brainRowExec.addView(btnStartServer)
        brainRowExec.addView(btnStopServerOnly)
        execCard.addView(brainRowExec)

        val btnTermuxCmd = Button(this).apply {
            text = "Ver Comando sh (Termux)"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#334155")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { showTermuxShDialog(null) }
        }
        execCard.addView(btnTermuxCmd)

        val endpointBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable("#0F172A", "#1E3A8A")
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        detectedEndpointText = TextView(this).apply {
            text = "IP do celular + porta do llamafile: detectando..."
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, 0, dp(6))
        }
        endpointBox.addView(detectedEndpointText)

        val endpointBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val btnDetectEndpoint = Button(this).apply {
            text = "Detectar IP + Porta"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#0284C7")
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { refreshDetectedEndpointAsync(showToast = true) }
        }
        val btnCopyEndpoint = Button(this).apply {
            text = "Usar/Copiar IP:Porta"
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            background = buttonDrawable("#1D4ED8")
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
            setOnClickListener { copyDetectedEndpointUrl() }
        }
        endpointBtnRow.addView(btnDetectEndpoint)
        endpointBtnRow.addView(btnCopyEndpoint)
        endpointBox.addView(endpointBtnRow)
        execCard.addView(endpointBox)

        brainWebUrlInput = EditText(this).apply {
            styleInput(this, "http://127.0.0.1:8080")
            setText(LlamaServerContract.baseUrl())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        execCard.addView(brainWebUrlInput)

        val browserRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        btnOpenBrowser = Button(this).apply {
            text = "Abrir no Navegador (:8080)"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#0F766E")
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { openServerInBrowser() }
        }
        val btnCheckHealth = Button(this).apply {
            text = "Testar /health"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#1E40AF")
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener { testHealthEndpoint() }
        }
        browserRow.addView(btnOpenBrowser)
        browserRow.addView(btnCheckHealth)
        execCard.addView(browserRow)

        serverLogText = TextView(this).apply {
            text = "API: GET /health · GET /v1/models · POST /v1/chat/completions"
            setTextColor(Color.parseColor("#6EE7B7"))
            setBackgroundColor(Color.parseColor("#020617"))
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        execCard.addView(serverLogText)

        execCard.addView(TextView(this).apply {
            text = "API OpenAI: GET ${LlamaServerContract.HEALTH_PATH} · GET ${LlamaServerContract.MODELS_PATH} · POST ${LlamaServerContract.CHAT_COMPLETIONS_PATH}\nGrifo Agent (Rust no PC/Linux) conecta-se ao servidor via IP:porta na LAN ou adb forward."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
            setPadding(0, dp(8), 0, 0)
        })
        root.addView(execCard)

        // 2. BAIXAR MODELOS E EMPACOTAR
        val downloadCard = makeCard()
        downloadCard.addView(
            makeSectionTitle(
                "2. Baixar Modelos e Empacotar",
                "Escolha um dos ${qwenPresets.size - 1} presets (Código, Texto, SD-Turbo ou Modelos Pesados) ou cole uma URL .gguf / .llamafile."
            )
        )

        val spinner = Spinner(this).apply {
            background = cardDrawable("#0F172A", "#334155")
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            qwenPresets.map { it.label }
        )
        downloadCard.addView(spinner)

        brainUrlInput = EditText(this).apply {
            styleInput(this, "Cole a URL do .gguf ou .llamafile para baixar")
            setText(qwenPresets[0].url)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        downloadCard.addView(brainUrlInput)

        var presetInitSkipped = false
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedPresetIndex = pos
                val preset = qwenPresets[pos]
                if (preset.url.isNotEmpty()) {
                    brainUrlInput.setText(preset.url)
                }
                if (presetInitSkipped) {
                    selectedDownloadedFile = null
                    refreshDownloadedLlms()
                }
                presetInitSkipped = true
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        brainProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        downloadCard.addView(brainProgress)

        brainStatusText = TextView(this).apply {
            text = getSavedBrainsSummary()
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(10))
        }
        downloadCard.addView(brainStatusText)

        val brainRowDownload = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val btnDownloadBrain = Button(this).apply {
            text = "Baixar + Empacotar Novo LLM"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#2563EB")
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { startDownloadBrain() }
        }
        val btnRemoveModels = Button(this).apply {
            text = "Remover Modelos"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#DC2626")
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnClickListener { showRemoveModelsDialog() }
        }
        brainRowDownload.addView(btnDownloadBrain)
        brainRowDownload.addView(btnRemoveModels)
        downloadCard.addView(brainRowDownload)

        root.addView(downloadCard)

        // 3. TERMUX NATIVO (SEM PROOT · VELOCIDADE MÁXIMA ARM64)
        val termuxCard = makeCard()
        termuxCard.addView(
            makeSectionTitle(
                "3. Termux Nativo (Sem PRoot · Velocidade Máxima)",
                "Executa llama-server ARM64 nativo ou sh ./modelo.llamafile --server sem interceptação ptrace do PRoot."
            )
        )

        termuxStatusText = TextView(this).apply {
            text = "Verificando Termux (com.termux)..."
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(0, 0, 0, dp(10))
        }
        termuxCard.addView(termuxStatusText)

        val btnCallTermux = Button(this).apply {
            text = "Chamar Termux e Rodar Servidor"
            setTextColor(Color.WHITE)
            textSize = 13f
            isAllCaps = false
            background = buttonDrawable("#059669")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { runLlamafileInTermux() }
        }
        termuxCard.addView(btnCallTermux)

        val btnInstallTermuxLlama = Button(this).apply {
            text = "Instalar llama-server ARM64 (pkg install llama-cpp)"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#0F766E")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { installTermuxLlamaServer() }
        }
        termuxCard.addView(btnInstallTermuxLlama)

        val termuxRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val btnUnlockTermux = Button(this).apply {
            text = "Liberar / Abrir Termux"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#334155")
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
            setOnClickListener { openOrUnlockTermux() }
        }
        val btnTermuxGithub = Button(this).apply {
            text = "GitHub Termux (GPLv3)"
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#1E293B")
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            setOnClickListener {
                launchBrowserIntent("https://github.com/termux/termux-app/releases")
            }
        }
        termuxRow.addView(btnUnlockTermux)
        termuxRow.addView(btnTermuxGithub)
        termuxCard.addView(termuxRow)

        termuxCommandInput = EditText(this).apply {
            styleInput(this, "Comando shell (ex: ls -la .brains)")
            setText("ls -la .brains")
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        termuxCard.addView(termuxCommandInput)

        val btnRunLocalShell = Button(this).apply {
            text = "Executar no Shell Local (LlamaProgrammer/)"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = buttonDrawable("#2563EB")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { runLocalShellCommand() }
        }
        termuxCard.addView(btnRunLocalShell)

        termuxOutputText = TextView(this).apply {
            text = "Saída do terminal integrado aparecerá aqui."
            setTextColor(Color.parseColor("#6EE7B7"))
            setBackgroundColor(Color.parseColor("#020617"))
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        termuxCard.addView(termuxOutputText)

        root.addView(termuxCard)

        scrollView.addView(root)
        return scrollView
    }

    private fun importLocalModelDocument(uri: Uri) {
        brainProgress.visibility = View.VISIBLE
        brainProgress.isIndeterminate = true
        brainStatusText.text = "Importando arquivo selecionado..."
        Thread {
            try {
                val cursor = contentResolver.query(uri, null, null, null, null)
                val displayName = cursor?.use {
                    val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (it.moveToFirst() && idx >= 0) it.getString(idx) else null
                }
                val safeName = (displayName ?: "model-${System.currentTimeMillis()}.llamafile")
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val destDir = if (safeName.endsWith(".gguf", true)) modelsDir else brainsDir
                val destFile = File(destDir, safeName)
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Não foi possível abrir o arquivo." }
                    FileOutputStream(destFile).use { output -> input.copyTo(output) }
                }
                if (safeName.endsWith(".llamafile", true)) {
                    destFile.setExecutable(true, false)
                }
                runOnUiThread {
                    selectedDownloadedFile = destFile
                    brainProgress.visibility = View.GONE
                    refreshDownloadedLlms()
                    brainStatusText.text = getSavedBrainsSummary()
                    Toast.makeText(this, "Importado: ${destFile.name}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    brainStatusText.text = "Falha ao importar: ${e.message}"
                }
            }
        }.start()
    }

    private fun resolveThreadsCount(): Int {
        return customThreadsCount.coerceIn(1, 20)
    }

    private fun resolveContextSize(): Int {
        val parsed = if (::ctxSizeInput.isInitialized) {
            ctxSizeInput.text.toString().trim().toIntOrNull()
        } else {
            null
        }
        return (parsed ?: customCtxSize).coerceIn(256, 32768)
    }

    private fun buildCliFlagsSuffix(): String {
        val flags = mutableListOf(
            "--threads ${resolveThreadsCount()}",
            "--ctx-size ${resolveContextSize()}"
        )
        if (useMlock) flags.add("--mlock")
        if (useNoMmap) flags.add("--no-mmap")
        return flags.joinToString(" ")
    }

    private fun refreshTuningPreview() {
        if (::tuningPreviewText.isInitialized) {
            tuningPreviewText.text = "Flags Termux/CLI: ${buildCliFlagsSuffix()}"
        }
    }

    private fun resolveTargetNames(preferDownloaded: Boolean = true): Pair<String, String> {
        val downloaded = if (preferDownloaded) selectedDownloadedFile?.takeIf { it.exists() } else null
        if (downloaded != null) {
            val dName = downloaded.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            if (dName.endsWith(".llamafile", true)) {
                val matchedPreset = qwenPresets.firstOrNull { it.outputLlamafileName.equals(dName, true) }
                val baseGguf = matchedPreset?.modelFileName
                    ?: (dName.removeSuffix(".llamafile").removeSuffix(".LLAMAFILE") + ".gguf")
                return baseGguf to dName
            }
            val outLlama = qwenPresets.firstOrNull { it.modelFileName.equals(dName, true) }?.outputLlamafileName
                ?: (dName.removeSuffix(".gguf").removeSuffix(".GGUF") + ".llamafile")
            return dName to outLlama
        }

        val rawUrl = brainUrlInput.text.toString().trim()
        val preset = qwenPresets.getOrNull(selectedPresetIndex)
        val pathName = try {
            File(URL(rawUrl).path).name.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
        val modelName = (pathName ?: preset?.modelFileName ?: "qwen2.5-coder-0.5b-instruct-q5_k_m.gguf")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outputName = if (modelName.endsWith(".llamafile", true)) {
            modelName
        } else if (preset != null && preset.url == rawUrl) {
            preset.outputLlamafileName
        } else {
            modelName.removeSuffix(".gguf").removeSuffix(".GGUF") + ".llamafile"
        }
        return modelName to outputName
    }

    private fun listDownloadedLlmFiles(): List<File> {
        val result = mutableListOf<File>()
        val seen = HashSet<String>()

        fun collectFrom(bDir: File, mDir: File) {
            bDir.listFiles()?.filter {
                it.isFile && it.name.endsWith(".llamafile", true)
            }?.sortedByDescending { it.lastModified() }?.forEach {
                if (seen.add(it.absolutePath)) result.add(it)
            }
            mDir.listFiles()?.filter {
                it.isFile && it.name.endsWith(".gguf", true)
            }?.sortedByDescending { it.lastModified() }?.forEach {
                if (seen.add(it.absolutePath)) result.add(it)
            }
        }

        collectFrom(brainsDir, modelsDir)

        if (hasSharedStoragePermission()) {
            val legacyBrains = File(Environment.getExternalStorageDirectory(), "WaylandDroid/.brains")
            val legacyModels = File(legacyBrains, "models")
            if (legacyBrains.isDirectory) {
                collectFrom(legacyBrains, legacyModels)
            }
        }
        return result
    }

    private fun refreshDownloadedLlms() {
        if (!::downloadedLlmsContainer.isInitialized) return
        downloadedLlmsContainer.removeAllViews()
        val files = listDownloadedLlmFiles()

        if (selectedDownloadedFile != null && selectedDownloadedFile?.exists() != true) {
            selectedDownloadedFile = null
        }
        if (selectedDownloadedFile == null && files.isNotEmpty()) {
            selectedDownloadedFile = files.first()
        }

        if (files.isEmpty()) {
            selectedDownloadedText.text = "Nenhum LLM baixado em LlamaProgrammer/.brains ainda."
            downloadedLlmsContainer.addView(TextView(this).apply {
                text = "Baixe um modelo abaixo (Baixar + Empacotar), importe um arquivo local ou coloque .llamafile / .gguf em LlamaProgrammer/.brains/."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
                background = cardDrawable("#0F172A", "#334155")
                setPadding(dp(12), dp(10), dp(12), dp(10))
            })
            return
        }

        val activeName = selectedDownloadedFile?.name ?: files.first().name
        selectedDownloadedText.text = "LLM selecionado para rodar: $activeName"

        for (file in files) {
            val isSelected = selectedDownloadedFile?.absolutePath == file.absolutePath
            val mb = max(1L, file.length() / (1024L * 1024L))
            val kindTag = if (file.name.endsWith(".llamafile", true)) ".llamafile" else "models/.gguf"
            val folderTag = if (file.absolutePath.contains("/WaylandDroid/")) "WaylandDroid · " else ""

            val itemCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardDrawable(
                    if (isSelected) "#172554" else "#0F172A",
                    if (isSelected) "#3B82F6" else "#334155"
                )
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    selectedDownloadedFile = file
                    refreshDownloadedLlms()
                }
            }

            itemCard.addView(TextView(this).apply {
                text = (if (isSelected) "▶ " else "• ") + file.name
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            })
            itemCard.addView(TextView(this).apply {
                text = "$folderTag$kindTag · ${mb} MB" + if (isSelected) " · Selecionado" else " · Toque para selecionar"
                setTextColor(Color.parseColor(if (isSelected) "#93C5FD" else "#94A3B8"))
                textSize = 11f
                setPadding(0, dp(2), 0, dp(8))
            })

            val rowBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowBtns.addView(Button(this).apply {
                text = "Rodar"
                setTextColor(Color.WHITE)
                textSize = 11f
                isAllCaps = false
                background = buttonDrawable("#7C3AED")
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(6) }
                setOnClickListener {
                    selectedDownloadedFile = file
                    refreshDownloadedLlms()
                    startLlamafileServer()
                }
            })
            rowBtns.addView(Button(this).apply {
                text = "Remover"
                setTextColor(Color.WHITE)
                textSize = 11f
                isAllCaps = false
                background = buttonDrawable("#DC2626")
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
                setOnClickListener {
                    AlertDialog.Builder(this@LlamaProgrammerActivity)
                        .setTitle("Remover LLM")
                        .setMessage("Deseja apagar '${file.name}'?")
                        .setPositiveButton("Remover") { _, _ ->
                            LlamaProgrammerService.stopServerOnly(this@LlamaProgrammerActivity)
                            file.delete()
                            if (selectedDownloadedFile?.absolutePath == file.absolutePath) {
                                selectedDownloadedFile = null
                            }
                            refreshDownloadedLlms()
                            brainStatusText.text = getSavedBrainsSummary()
                        }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            })
            itemCard.addView(rowBtns)
            downloadedLlmsContainer.addView(itemCard)
        }
    }

    private fun buildArgsText(modelName: String): String {
        val hw = hardwareOptions.getOrNull(selectedHardwareIndex) ?: hardwareOptions[0]
        val threads = resolveThreadsCount()
        val ctxSize = resolveContextSize()
        val args = mutableListOf(
            "-m",
            "/zip/$modelName",
            "--ctx-size",
            ctxSize.toString(),
            "-n",
            "512",
            "--threads",
            threads.toString(),
            "--gpu",
            hw.backend,
            "-ngl",
            hw.gpuLayers.toString()
        )
        if (useMlock) {
            args.add("--mlock")
        }
        if (useNoMmap) {
            args.add("--no-mmap")
        } else {
            args.add("--load-mode")
            args.add("mmap")
        }
        args.add("...")
        return args.joinToString("\n") + "\n"
    }

    private fun resolveTargetUrl(modelName: String, outputName: String): String {
        val mStem = modelName.substringBeforeLast('.').lowercase()
        val oStem = outputName.substringBeforeLast('.').lowercase()
        val presetMatch = qwenPresets.firstOrNull {
            it.modelFileName.equals(modelName, true) ||
                it.outputLlamafileName.equals(outputName, true) ||
                it.modelFileName.substringBeforeLast('.').lowercase() == mStem ||
                it.outputLlamafileName.substringBeforeLast('.').lowercase() == oStem
        }
        val inputUrl = brainUrlInput.text.toString().trim()
        if (inputUrl.isNotEmpty() &&
            (inputUrl.contains(modelName, ignoreCase = true) || inputUrl.contains(outputName, ignoreCase = true))
        ) {
            return inputUrl
        }
        return presetMatch?.url ?: inputUrl.ifEmpty { qwenPresets[0].url }
    }

    private fun buildTermuxUnlockPrefix(): String {
        return "mkdir -p ~/.termux && (grep -q 'allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || (echo 'allow-external-apps=true' >> ~/.termux/termux.properties && (termux-reload-settings >/dev/null 2>&1 || true)))"
    }

    private fun resolveQuickShCommand(modelName: String, outputName: String): String {
        val runMode = nativeRunModes.getOrNull(selectedRunModeIndex)?.mode ?: "termux_llama_server"
        val hw = hardwareOptions.getOrNull(selectedHardwareIndex) ?: hardwareOptions[0]
        val cliFlags = buildCliFlagsSuffix()
        val rawUrl = resolveTargetUrl(modelName, outputName)
        val appModelsDir = modelsDir.absolutePath
        val appBrainsDir = brainsDir.absolutePath
        val unlockPrefix = buildTermuxUnlockPrefix()
        val portVal = currentServerPort()
        val bindHost = if (exposeLan) LlamaServerContract.LAN_HOST else LlamaServerContract.LOCAL_HOST

        if (runMode == "llamafile_sh") {
            return "$unlockPrefix; BRAINS_DIR=\"\$HOME/LlamaProgrammer/.brains\"; mkdir -p \"\$BRAINS_DIR/models\" && cd \"\$BRAINS_DIR\" && (for l in \"$appBrainsDir/$outputName\" \"/sdcard/LlamaProgrammer/.brains/$outputName\" \"/storage/emulated/0/LlamaProgrammer/.brains/$outputName\" \"/sdcard/WaylandDroid/.brains/$outputName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/$outputName\"; do [ -r \"\$l\" ] && [ -s \"\$l\" ] && [ ! -s \"\$BRAINS_DIR/$outputName\" ] && cp \"\$l\" \"\$BRAINS_DIR/$outputName\" 2>/dev/null && chmod 755 \"\$BRAINS_DIR/$outputName\" && break; done || true); (sh \"\$BRAINS_DIR/$outputName\" --server --nobrowser --host $bindHost --port $portVal $cliFlags || (command -v unzip >/dev/null 2>&1 || pkg install -y unzip; command -v llama-server >/dev/null 2>&1 || pkg install -y llama-cpp; [ -s \"\$BRAINS_DIR/$outputName\" ] && unzip -o \"\$BRAINS_DIR/$outputName\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true; M=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf \"$appModelsDir\"/*.gguf /sdcard/LlamaProgrammer/.brains/models/*.gguf /sdcard/WaylandDroid/.brains/models/*.gguf 2>/dev/null | head -n1); [ -s \"\$M\" ] && llama-server -m \"\$M\" --host $bindHost --port $portVal $cliFlags -ngl ${hw.gpuLayers})) || echo 'ERRO: $outputName não encontrado.'"
        }
        if (modelName.endsWith(".llamafile", true)) {
            return "$unlockPrefix; command -v llama-server >/dev/null 2>&1 || (pkg update -y && pkg install -y llama-cpp unzip); BRAINS_DIR=\"\$HOME/LlamaProgrammer/.brains\"; mkdir -p \"\$BRAINS_DIR/models\" && cd \"\$BRAINS_DIR\"; for l in \"$appBrainsDir/$outputName\" \"/sdcard/LlamaProgrammer/.brains/$outputName\" \"/sdcard/WaylandDroid/.brains/$outputName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/$outputName\" \"\$BRAINS_DIR/$outputName\"; do if [ -r \"\$l\" ] && [ -s \"\$l\" ]; then unzip -o \"\$l\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true; break; fi; done; M=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf \"$appModelsDir\"/*.gguf /sdcard/LlamaProgrammer/.brains/models/*.gguf /sdcard/WaylandDroid/.brains/models/*.gguf 2>/dev/null | head -n1); if [ ! -s \"\$M\" ]; then curl -fL --retry 3 -C - -o \"\$BRAINS_DIR/$outputName.part\" '$rawUrl' && mv \"\$BRAINS_DIR/$outputName.part\" \"\$BRAINS_DIR/$outputName\" && unzip -o \"\$BRAINS_DIR/$outputName\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true; M=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf 2>/dev/null | head -n1); fi; [ -s \"\$M\" ] && llama-server -m \"\$M\" --host $bindHost --port $portVal $cliFlags -ngl ${hw.gpuLayers} || echo 'ERRO: Nenhum GGUF válido encontrado para $outputName.'"
        }
        return "$unlockPrefix; command -v llama-server >/dev/null 2>&1 || (pkg update -y && pkg install -y llama-cpp curl); BRAINS_DIR=\"\$HOME/LlamaProgrammer/.brains\"; mkdir -p \"\$BRAINS_DIR/models\" && cd \"\$BRAINS_DIR\"; M=\"\"; for p in \"$appModelsDir/$modelName\" \"/sdcard/LlamaProgrammer/.brains/models/$modelName\" \"/storage/emulated/0/LlamaProgrammer/.brains/models/$modelName\" \"/sdcard/WaylandDroid/.brains/models/$modelName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/models/$modelName\" \"\$BRAINS_DIR/models/$modelName\"; do if [ -r \"\$p\" ] && [ -s \"\$p\" ]; then M=\"\$p\"; break; fi; done; if [ -z \"\$M\" ]; then for l in \"$appBrainsDir/$outputName\" \"/sdcard/LlamaProgrammer/.brains/$outputName\" \"/sdcard/WaylandDroid/.brains/$outputName\" \"\$BRAINS_DIR/$outputName\"; do if [ -r \"\$l\" ] && [ -s \"\$l\" ]; then (command -v unzip >/dev/null 2>&1 || pkg install -y unzip) && unzip -o \"\$l\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true; break; fi; done; M=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf 2>/dev/null | head -n1); fi; if [ ! -s \"\$M\" ]; then echo 'Baixando $modelName...'; curl -fL --retry 3 -C - -o \"\$BRAINS_DIR/models/$modelName.part\" '$rawUrl' && mv \"\$BRAINS_DIR/models/$modelName.part\" \"\$BRAINS_DIR/models/$modelName\" && M=\"\$BRAINS_DIR/models/$modelName\" || rm -f \"\$BRAINS_DIR/models/$modelName.part\"; fi; [ -s \"\$M\" ] && llama-server -m \"\$M\" --host $bindHost --port $portVal $cliFlags -ngl ${hw.gpuLayers} || echo 'ERRO: Falha ao localizar ou baixar $modelName.'"
    }

    private fun buildTermuxSetupAndRunCommand(): String {
        val (modelName, outputName) = resolveTargetNames()
        val rawUrl = resolveTargetUrl(modelName, outputName)
        val argsText = buildArgsText(modelName).trimEnd()
        val runMode = nativeRunModes.getOrNull(selectedRunModeIndex)?.mode ?: "termux_llama_server"
        val hw = hardwareOptions.getOrNull(selectedHardwareIndex) ?: hardwareOptions[0]
        val cliFlags = buildCliFlagsSuffix()
        val appModelsDir = modelsDir.absolutePath
        val appBrainsDir = brainsDir.absolutePath
        val unlockPrefix = buildTermuxUnlockPrefix()
        val portVal = currentServerPort()
        val bindHost = if (exposeLan) LlamaServerContract.LAN_HOST else LlamaServerContract.LOCAL_HOST

        if (runMode == "llamafile_sh") {
            return buildString {
                appendLine(unlockPrefix)
                appendLine("BRAINS_DIR=\"\$HOME/LlamaProgrammer/.brains\"")
                appendLine("mkdir -p \"\$BRAINS_DIR/models\" && cd \"\$BRAINS_DIR\"")
                appendLine("if [ ! -s \"\$BRAINS_DIR/$outputName\" ]; then")
                appendLine("  for l in \"$appBrainsDir/$outputName\" \"/sdcard/LlamaProgrammer/.brains/$outputName\" \"/storage/emulated/0/LlamaProgrammer/.brains/$outputName\" \"/sdcard/WaylandDroid/.brains/$outputName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/$outputName\"; do")
                appendLine("    if [ -r \"\$l\" ] && [ -s \"\$l\" ]; then cp \"\$l\" \"\$BRAINS_DIR/$outputName\" 2>/dev/null && chmod 755 \"\$BRAINS_DIR/$outputName\"; break; fi")
                appendLine("  done")
                appendLine("fi")
                appendLine("MODEL_PATH=\"\"")
                appendLine("for p in \"$appModelsDir/$modelName\" \"/sdcard/LlamaProgrammer/.brains/models/$modelName\" \"/storage/emulated/0/LlamaProgrammer/.brains/models/$modelName\" \"/sdcard/WaylandDroid/.brains/models/$modelName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/models/$modelName\" \"\$BRAINS_DIR/models/$modelName\"; do")
                appendLine("  if [ -r \"\$p\" ] && [ -s \"\$p\" ]; then MODEL_PATH=\"\$p\"; break; fi")
                appendLine("done")
                appendLine("if [ ! -s \"\$BRAINS_DIR/$outputName\" ]; then")
                appendLine("  if [ -z \"\$MODEL_PATH\" ]; then curl -fL --retry 3 -C - -o \"\$BRAINS_DIR/models/$modelName.part\" '$rawUrl' && mv \"\$BRAINS_DIR/models/$modelName.part\" \"\$BRAINS_DIR/models/$modelName\" && MODEL_PATH=\"\$BRAINS_DIR/models/$modelName\"; else [ \"\$MODEL_PATH\" != \"\$BRAINS_DIR/models/$modelName\" ] && cp \"\$MODEL_PATH\" \"\$BRAINS_DIR/models/$modelName\" 2>/dev/null || true; fi")
                appendLine("  if [ ! -s \"\$BRAINS_DIR/llamafile\" ]; then curl -fL --retry 3 -o \"\$BRAINS_DIR/llamafile.part\" '$LLAMAFILE_BASE_URL/llamafile-$LLAMAFILE_VERSION' && mv \"\$BRAINS_DIR/llamafile.part\" \"\$BRAINS_DIR/llamafile\" && chmod 755 \"\$BRAINS_DIR/llamafile\"; fi")
                appendLine("  if [ ! -s \"\$BRAINS_DIR/zipalign\" ]; then curl -fL --retry 3 -o \"\$BRAINS_DIR/zipalign.part\" '$LLAMAFILE_BASE_URL/zipalign-$LLAMAFILE_VERSION' && mv \"\$BRAINS_DIR/zipalign.part\" \"\$BRAINS_DIR/zipalign\" && chmod 755 \"\$BRAINS_DIR/zipalign\"; fi")
                appendLine("  cat << 'EOF' > \"\$BRAINS_DIR/models/.args\"")
                appendLine(argsText)
                appendLine("EOF")
                appendLine("  [ -s \"\$BRAINS_DIR/models/$modelName\" ] && cp \"\$BRAINS_DIR/llamafile\" \"\$BRAINS_DIR/$outputName\" && (cd \"\$BRAINS_DIR/models\" && sh ../zipalign -j0 ../$outputName $modelName .args)")
                appendLine("fi")
                appendLine("LLAMAFILE_OK=0")
                appendLine("if [ -s \"\$BRAINS_DIR/$outputName\" ]; then sh \"\$BRAINS_DIR/$outputName\" --server --nobrowser --host $bindHost --port $portVal $cliFlags && LLAMAFILE_OK=1 || LLAMAFILE_OK=0; fi")
                appendLine("if [ \"\$LLAMAFILE_OK\" = \"0\" ]; then")
                appendLine("  echo 'Aviso: sh .llamafile falhou neste kernel (PHDR/APE). Iniciando via llama-server ARM64 nativo...'")
                appendLine("  if [ ! -s \"\$BRAINS_DIR/models/$modelName\" ] && [ -s \"\$BRAINS_DIR/$outputName\" ]; then")
                appendLine("    command -v unzip >/dev/null 2>&1 || pkg install -y unzip")
                appendLine("    unzip -o \"\$BRAINS_DIR/$outputName\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true")
                appendLine("  fi")
                appendLine("  M=\"\$MODEL_PATH\"")
                appendLine("  [ ! -s \"\$M\" ] && M=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf \"$appModelsDir\"/*.gguf /sdcard/LlamaProgrammer/.brains/models/*.gguf /sdcard/WaylandDroid/.brains/models/*.gguf 2>/dev/null | head -n1)")
                appendLine("  if [ ! -s \"\$M\" ]; then curl -fL --retry 3 -C - -o \"\$BRAINS_DIR/models/$modelName.part\" '$rawUrl' && mv \"\$BRAINS_DIR/models/$modelName.part\" \"\$BRAINS_DIR/models/$modelName\" && M=\"\$BRAINS_DIR/models/$modelName\"; fi")
                appendLine("  command -v llama-server >/dev/null 2>&1 || (pkg update -y && pkg install -y llama-cpp)")
                appendLine("  [ -s \"\$M\" ] && llama-server -m \"\$M\" --host $bindHost --port $portVal $cliFlags -ngl ${hw.gpuLayers} || echo 'ERRO: Falha ao preparar $outputName / $modelName.'")
                append("fi")
            }
        }

        if (modelName.endsWith(".llamafile", true)) {
            return buildString {
                appendLine(unlockPrefix)
                appendLine("BRAINS_DIR=\"\$HOME/LlamaProgrammer/.brains\"")
                appendLine("mkdir -p \"\$BRAINS_DIR/models\" && cd \"\$BRAINS_DIR\"")
                appendLine("if [ ! -s \"\$BRAINS_DIR/$outputName\" ]; then")
                appendLine("  for l in \"$appBrainsDir/$outputName\" \"/sdcard/LlamaProgrammer/.brains/$outputName\" \"/storage/emulated/0/LlamaProgrammer/.brains/$outputName\" \"/sdcard/WaylandDroid/.brains/$outputName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/$outputName\"; do")
                appendLine("    if [ -r \"\$l\" ] && [ -s \"\$l\" ]; then cp \"\$l\" \"\$BRAINS_DIR/$outputName\" 2>/dev/null && chmod 755 \"\$BRAINS_DIR/$outputName\"; break; fi")
                appendLine("  done")
                appendLine("fi")
                appendLine("if [ ! -s \"\$BRAINS_DIR/$outputName\" ]; then curl -fL --retry 3 -C - -o \"\$BRAINS_DIR/$outputName.part\" '$rawUrl' && mv \"\$BRAINS_DIR/$outputName.part\" \"\$BRAINS_DIR/$outputName\" && chmod 755 \"\$BRAINS_DIR/$outputName\"; fi")
                appendLine("if [ -n \"\$TERMUX_VERSION\" ] || [ -d /data/data/com.termux ]; then")
                appendLine("  command -v llama-server >/dev/null 2>&1 || (pkg update -y && pkg install -y llama-cpp unzip)")
                appendLine("  command -v unzip >/dev/null 2>&1 || pkg install -y unzip")
                appendLine("  [ -s \"\$BRAINS_DIR/$outputName\" ] && unzip -o \"\$BRAINS_DIR/$outputName\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true")
                appendLine("  M=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf \"$appModelsDir\"/*.gguf /sdcard/LlamaProgrammer/.brains/models/*.gguf /sdcard/WaylandDroid/.brains/models/*.gguf 2>/dev/null | head -n1)")
                appendLine("  if [ -s \"\$M\" ]; then llama-server -m \"\$M\" --host $bindHost --port $portVal $cliFlags -ngl ${hw.gpuLayers}; else echo 'ERRO: Nenhum arquivo .gguf válido extraído ou baixado.'; fi")
                appendLine("else")
                appendLine("  sh \"\$BRAINS_DIR/$outputName\" --server --nobrowser --host $bindHost --port $portVal $cliFlags")
                append("fi")
            }
        }

        return buildString {
            appendLine(unlockPrefix)
            appendLine("BRAINS_DIR=\"\$HOME/LlamaProgrammer/.brains\"")
            appendLine("mkdir -p \"\$BRAINS_DIR/models\" && cd \"\$BRAINS_DIR\"")
            appendLine("MODEL_PATH=\"\"")
            appendLine("for p in \"$appModelsDir/$modelName\" \"/sdcard/LlamaProgrammer/.brains/models/$modelName\" \"/storage/emulated/0/LlamaProgrammer/.brains/models/$modelName\" \"/sdcard/WaylandDroid/.brains/models/$modelName\" \"\$HOME/storage/shared/LlamaProgrammer/.brains/models/$modelName\" \"\$BRAINS_DIR/models/$modelName\"; do")
            appendLine("  if [ -r \"\$p\" ] && [ -s \"\$p\" ]; then MODEL_PATH=\"\$p\"; break; fi")
            appendLine("done")
            appendLine("if [ -z \"\$MODEL_PATH\" ]; then")
            appendLine("  for l in \"$appBrainsDir/$outputName\" \"/sdcard/LlamaProgrammer/.brains/$outputName\" \"/storage/emulated/0/LlamaProgrammer/.brains/$outputName\" \"/sdcard/WaylandDroid/.brains/$outputName\" \"\$BRAINS_DIR/$outputName\"; do")
            appendLine("    if [ -r \"\$l\" ] && [ -s \"\$l\" ]; then")
            appendLine("      command -v unzip >/dev/null 2>&1 || pkg install -y unzip")
            appendLine("      unzip -o \"\$l\" '*.gguf' -d \"\$BRAINS_DIR/models\" >/dev/null 2>&1 || true")
            appendLine("      [ -s \"\$BRAINS_DIR/models/$modelName\" ] && MODEL_PATH=\"\$BRAINS_DIR/models/$modelName\" && break")
            appendLine("    fi")
            appendLine("  done")
            appendLine("fi")
            appendLine("if [ -z \"\$MODEL_PATH\" ]; then")
            appendLine("  echo 'Baixando modelo GGUF ($modelName)...'")
            appendLine("  if curl -fL --retry 3 -C - -o \"\$BRAINS_DIR/models/$modelName.part\" '$rawUrl'; then")
            appendLine("    mv \"\$BRAINS_DIR/models/$modelName.part\" \"\$BRAINS_DIR/models/$modelName\"")
            appendLine("    MODEL_PATH=\"\$BRAINS_DIR/models/$modelName\"")
            appendLine("  else")
            appendLine("    rm -f \"\$BRAINS_DIR/models/$modelName.part\"")
            appendLine("  fi")
            appendLine("fi")
            appendLine("if [ -z \"\$MODEL_PATH\" ] || [ ! -s \"\$MODEL_PATH\" ]; then")
            appendLine("  MODEL_PATH=\$(ls -S \"\$BRAINS_DIR/models\"/*.gguf \"$appModelsDir\"/*.gguf /sdcard/LlamaProgrammer/.brains/models/*.gguf /sdcard/WaylandDroid/.brains/models/*.gguf 2>/dev/null | head -n1)")
            appendLine("fi")
            appendLine("if [ -z \"\$MODEL_PATH\" ] || [ ! -s \"\$MODEL_PATH\" ]; then")
            appendLine("  echo 'ERRO: Modelo $modelName não encontrado e download falhou ($rawUrl).'")
            appendLine("  echo 'Verifique a internet ou baixe pelo app em 2. Baixar Modelos e Empacotar.'")
            appendLine("else")
            appendLine("  cat << 'EOF' > \"\$BRAINS_DIR/models/.args\"")
            appendLine(argsText)
            appendLine("EOF")
            appendLine("  if [ -n \"\$TERMUX_VERSION\" ] || [ -d /data/data/com.termux ]; then")
            appendLine("    command -v llama-server >/dev/null 2>&1 || (pkg update -y && pkg install -y llama-cpp)")
            appendLine("    llama-server -m \"\$MODEL_PATH\" --host $bindHost --port $portVal $cliFlags -ngl ${hw.gpuLayers}")
            appendLine("  else")
            appendLine("    if [ ! -s \"\$BRAINS_DIR/$outputName\" ]; then")
            appendLine("      if [ ! -s \"\$BRAINS_DIR/llamafile\" ]; then curl -fL --retry 3 -o \"\$BRAINS_DIR/llamafile.part\" '$LLAMAFILE_BASE_URL/llamafile-$LLAMAFILE_VERSION' && mv \"\$BRAINS_DIR/llamafile.part\" \"\$BRAINS_DIR/llamafile\" && chmod 755 \"\$BRAINS_DIR/llamafile\"; fi")
            appendLine("      if [ ! -s \"\$BRAINS_DIR/zipalign\" ]; then curl -fL --retry 3 -o \"\$BRAINS_DIR/zipalign.part\" '$LLAMAFILE_BASE_URL/zipalign-$LLAMAFILE_VERSION' && mv \"\$BRAINS_DIR/zipalign.part\" \"\$BRAINS_DIR/zipalign\" && chmod 755 \"\$BRAINS_DIR/zipalign\"; fi")
            appendLine("      cp \"\$BRAINS_DIR/llamafile\" \"\$BRAINS_DIR/$outputName\" && (cd \"\$BRAINS_DIR/models\" && sh ../zipalign -j0 ../$outputName $modelName .args)")
            appendLine("    fi")
            appendLine("    sh \"\$BRAINS_DIR/$outputName\" --server --nobrowser --host $bindHost --port $portVal $cliFlags")
            appendLine("  fi")
            append("fi")
        }
    }

    private fun showRemoveModelsDialog() {
        val modelFiles = mutableListOf<File>()
        brainsDir.listFiles()?.filter {
            it.isFile && (it.name.endsWith(".llamafile", true) || it.name == "llamafile" || it.name == "zipalign" || it.name == "run_server.sh")
        }?.sortedBy { it.name }?.let { modelFiles.addAll(it) }

        modelsDir.listFiles()?.filter {
            it.isFile && (it.name.endsWith(".gguf", true) || it.name == ".args")
        }?.sortedBy { it.name }?.let { modelFiles.addAll(it) }

        if (modelFiles.isEmpty()) {
            Toast.makeText(this, "Nenhum modelo salvo em LlamaProgrammer/.brains.", Toast.LENGTH_SHORT).show()
            brainStatusText.text = getSavedBrainsSummary()
            return
        }

        val labels = modelFiles.map { f ->
            val mb = max(1L, f.length() / (1024L * 1024L))
            val prefix = if (f.parentFile?.name == "models") "models/" else ""
            "$prefix${f.name} (${mb} MB)"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Remover Modelos (LlamaProgrammer/.brains)")
            .setItems(labels) { _, which ->
                val target = modelFiles[which]
                AlertDialog.Builder(this)
                    .setTitle("Confirmar Remoção")
                    .setMessage("Deseja apagar '${target.name}' de LlamaProgrammer/.brains?")
                    .setPositiveButton("Remover") { _, _ ->
                        LlamaProgrammerService.stopServerOnly(this)
                        val deleted = target.delete()
                        if (selectedDownloadedFile?.absolutePath == target.absolutePath) {
                            selectedDownloadedFile = null
                        }
                        refreshDownloadedLlms()
                        brainStatusText.text = getSavedBrainsSummary()
                        Toast.makeText(
                            this,
                            if (deleted) "Removido: ${target.name}" else "Não foi possível remover.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .setNeutralButton("Apagar Todos") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Apagar Todos os Modelos?")
                    .setMessage("Isso removerá todos os arquivos .llamafile e .gguf de LlamaProgrammer/.brains.")
                    .setPositiveButton("Apagar Tudo") { _, _ ->
                        LlamaProgrammerService.stopServerOnly(this)
                        var count = 0
                        modelFiles.forEach { if (it.delete()) count++ }
                        selectedDownloadedFile = null
                        refreshDownloadedLlms()
                        brainStatusText.text = getSavedBrainsSummary()
                        Toast.makeText(this, "$count arquivo(s) removido(s).", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun getAvailableMb(dir: File): Long {
        return try {
            val st = StatFs(dir.absolutePath)
            st.availableBytes / (1024L * 1024L)
        } catch (_: Exception) {
            -1L
        }
    }

    private fun getSavedBrainsSummary(): String {
        val llamafiles = brainsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".llamafile", true) } ?: emptyList()
        val ggufs = modelsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".gguf", true) } ?: emptyList()
        val freeMb = getAvailableMb(brainsDir)
        val freeLabel = if (freeMb >= 0L) " · Espaço livre: ${freeMb} MB" else ""
        if (llamafiles.isEmpty() && ggufs.isEmpty()) {
            return "Nenhum .llamafile/.gguf salvo ainda$freeLabel. Toque em Baixar + Empacotar ou importe local."
        }
        val parts = mutableListOf<String>()
        llamafiles.forEach { parts.add("${it.name} (${it.length() / (1024 * 1024)} MB)") }
        ggufs.forEach { parts.add("models/${it.name} (${it.length() / (1024 * 1024)} MB)") }
        return "Salvos: " + parts.joinToString(", ") + freeLabel
    }

    private fun checkServerHealth(baseUrl: String): Boolean {
        return try {
            val clean = baseUrl.trimEnd('/')
            val conn = (URL("$clean${LlamaServerContract.HEALTH_PATH}").openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 900
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    private fun testHealthEndpoint() {
        val baseUrl = brainWebUrlInput.text.toString().trim().ifEmpty { LlamaServerContract.baseUrl(port = currentServerPort()) }
        serverLogText.text = "Testando $baseUrl${LlamaServerContract.HEALTH_PATH}..."
        Thread {
            val statusMsg = try {
                val clean = baseUrl.trimEnd('/')
                val conn = (URL("$clean${LlamaServerContract.HEALTH_PATH}").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1800
                    readTimeout = 1800
                }
                val code = conn.responseCode
                val body = runCatching {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText()?.take(220)
                }.getOrNull().orEmpty()
                conn.disconnect()
                "HTTP $code em $clean/health\n$body"
            } catch (e: Exception) {
                "Servidor ainda não respondeu em $baseUrl: ${e.message}"
            }
            runOnUiThread {
                serverLogText.text = statusMsg
                refreshBackgroundBanner()
            }
        }.start()
    }

    private fun downloadToFile(urlStr: String, destFile: File, label: String) {
        val partFile = File(destFile.parentFile, destFile.name + ".download-part")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        fun openDownloadConn(rangeStart: Long): HttpURLConnection {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15000
                readTimeout = 30000
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            conn.connect()
            return conn
        }

        var conn = openDownloadConn(existingBytes)
        if (conn.responseCode == 416) {
            conn.disconnect()
            partFile.delete()
            existingBytes = 0L
            conn = openDownloadConn(0L)
        }

        val code = conn.responseCode
        if (code !in 200..299 && code != 206) {
            conn.disconnect()
            throw Exception("$label: HTTP $code")
        }

        val isResuming = (code == 206 && existingBytes > 0L)
        if (!isResuming && existingBytes > 0L) {
            existingBytes = 0L
        }

        val remainingLen = conn.contentLengthLong
        val total = if (remainingLen > 0L) existingBytes + remainingLen else -1L
        val freeBytes = try {
            StatFs(destFile.parentFile?.absolutePath ?: filesDir.absolutePath).availableBytes
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
        if (remainingLen > 0L && freeBytes < remainingLen + (32L * 1024L * 1024L)) {
            conn.disconnect()
            val availMb = freeBytes / (1024L * 1024L)
            val needMb = (remainingLen / (1024L * 1024L)) + 32L
            throw Exception("Espaço insuficiente para $label: livre ${availMb} MB, necessário ${needMb} MB.")
        }

        runOnUiThread {
            if (total > 0) {
                brainProgress.isIndeterminate = false
                brainProgress.progress = ((existingBytes * 100) / total).toInt().coerceIn(0, 100)
            } else {
                brainProgress.isIndeterminate = true
            }
            if (freeBytes < 1024L * 1024L * 1024L) {
                Toast.makeText(
                    this,
                    "Aviso: pouco espaço livre (${freeBytes / (1024L * 1024L)} MB).",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        conn.inputStream.use { input ->
            FileOutputStream(partFile, isResuming).use { output ->
                val buf = ByteArray(16384)
                var downloaded = existingBytes
                var lastUi = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastUi > 300) {
                        lastUi = now
                        val mb = downloaded / (1024 * 1024)
                        val pct = if (total > 0) ((downloaded * 100) / total).toInt() else 0
                        runOnUiThread {
                            if (total > 0) brainProgress.progress = pct
                            val modeTag = if (isResuming) "Retomando" else "Baixando"
                            brainStatusText.text = "$modeTag $label: ${mb} MB (${pct}%)"
                        }
                    }
                }
            }
        }
        conn.disconnect()
        if (destFile.exists()) destFile.delete()
        if (!partFile.renameTo(destFile)) {
            partFile.copyTo(destFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun startDownloadBrain() {
        val rawUrl = brainUrlInput.text.toString().trim()
        val parsed = try { URL(rawUrl) } catch (_: Exception) { null }
        if (parsed == null || parsed.protocol != "https") {
            brainStatusText.text = "Informe uma URL HTTPS válida (.gguf ou .llamafile)."
            return
        }

        val (modelName, outputName) = resolveTargetNames(preferDownloaded = false)
        val isDirectLlamafile = modelName.endsWith(".llamafile", true)

        brainProgress.visibility = View.VISIBLE
        brainProgress.isIndeterminate = true
        brainStatusText.text = "Preparando motor llamafile-$LLAMAFILE_VERSION + $outputName..."

        Thread {
            try {
                if (isDirectLlamafile) {
                    val outFile = File(brainsDir, outputName)
                    downloadToFile(rawUrl, outFile, outputName)
                    outFile.setExecutable(true, false)
                    selectedDownloadedFile = outFile
                } else {
                    val llamafileBin = File(brainsDir, "llamafile")
                    if (!llamafileBin.exists()) {
                        downloadToFile("$LLAMAFILE_BASE_URL/llamafile-$LLAMAFILE_VERSION", llamafileBin, "llamafile")
                    }
                    llamafileBin.setExecutable(true, false)

                    val zipalignBin = File(brainsDir, "zipalign")
                    if (!zipalignBin.exists()) {
                        downloadToFile("$LLAMAFILE_BASE_URL/zipalign-$LLAMAFILE_VERSION", zipalignBin, "zipalign")
                    }
                    zipalignBin.setExecutable(true, false)

                    val ggufFile = File(modelsDir, modelName)
                    if (!ggufFile.exists()) {
                        downloadToFile(rawUrl, ggufFile, modelName)
                    }

                    val argsFile = File(modelsDir, ".args")
                    argsFile.writeText(buildArgsText(modelName))

                    runOnUiThread {
                        brainProgress.isIndeterminate = true
                        brainStatusText.text = "Empacotando $outputName com zipalign + .args..."
                    }

                    val outputFile = File(brainsDir, outputName)
                    llamafileBin.copyTo(outputFile, overwrite = true)
                    outputFile.setExecutable(true, false)

                    try {
                        val proc = ProcessBuilder(
                            "sh",
                            zipalignBin.absolutePath,
                            "-j0",
                            outputFile.absolutePath,
                            modelName,
                            ".args"
                        ).directory(modelsDir).redirectErrorStream(true).start()
                        val exit = proc.waitFor()
                        if (exit != 0) {
                            outputFile.delete()
                            selectedDownloadedFile = ggufFile
                        } else {
                            argsFile.delete()
                            selectedDownloadedFile = outputFile
                        }
                    } catch (_: Exception) {
                        outputFile.delete()
                        selectedDownloadedFile = ggufFile
                    }
                }

                File(brainsDir, "run_server.sh").writeText(
                    "#!/system/bin/sh\n" + buildTermuxSetupAndRunCommand() + "\n"
                )

                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    refreshDownloadedLlms()
                    brainStatusText.text = getSavedBrainsSummary() + "\nToque em 'Executar Selecionado (:$serverPort)' para subir."
                    Toast.makeText(this, "Modelo pronto em LlamaProgrammer/.brains/", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    brainStatusText.text = "Erro ao baixar/empacotar: ${e.message}"
                }
            }
        }.start()
    }

    private fun currentServerPort(): Int {
        val parsedTop = if (::topServerPortInput.isInitialized) topServerPortInput.text.toString().trim().toIntOrNull() else null
        return (parsedTop ?: serverPort).coerceIn(1024, 65535)
    }

    private fun setExposeLanChecked(checked: Boolean) {
        syncingLanControls = true
        exposeLan = checked
        if (::topExposeLanCheck.isInitialized && topExposeLanCheck.isChecked != checked) {
            topExposeLanCheck.isChecked = checked
        }
        syncingLanControls = false
        refreshLanStatus()
    }

    private fun setPortInput(portVal: Int) {
        syncingLanControls = true
        serverPort = portVal
        val str = portVal.toString()
        if (::topServerPortInput.isInitialized && topServerPortInput.text.toString().trim() != str) {
            topServerPortInput.setText(str)
        }
        syncingLanControls = false
    }

    private fun refreshLanStatus(detected: EndpointDetector.LlamafileEndpointDetection? = null) {
        val port = detected?.activePort ?: detectedLlamafilePort ?: currentServerPort()
        val ips = detected?.lanIps ?: EndpointDetector(this).getLanIpAddresses()
        val ipStr = ips.firstOrNull() ?: "sem Wi-Fi/Hotspot"
        val statusMsg = if (LlamaProgrammerService.isForwarderRunning) {
            if (::btnTopExposeLan.isInitialized) {
                btnTopExposeLan.text = "Fechar Rede :${LlamaProgrammerService.forwarderPublicPort}"
                btnTopExposeLan.background = buttonDrawable("#DC2626")
            }
            "PORTA EXPOSTA NA REDE: http://$ipStr:${LlamaProgrammerService.forwarderPublicPort} -> 127.0.0.1:${LlamaProgrammerService.forwarderTargetPort}"
        } else {
            if (::btnTopExposeLan.isInitialized) {
                btnTopExposeLan.text = "Expor na Rede"
                btnTopExposeLan.background = buttonDrawable("#2563EB")
            }
            val activeTag = if (detected?.activePort != null) "llamafile ATIVO em :$port" else "porta padrão :$port"
            if (exposeLan) {
                "Modo LAN 0.0.0.0 ativo ($activeTag) -> http://$ipStr:$port"
            } else {
                "IP do celular: $ipStr · $activeTag · URL: http://$ipStr:$port"
            }
        }
        if (::topLanStatusText.isInitialized) topLanStatusText.text = statusMsg
    }

    private fun refreshDetectedEndpointAsync(showToast: Boolean) {
        Thread {
            val det = EndpointDetector(this).detectLlamafileEndpoint(currentServerPort())
            runOnUiThread {
                val activePort = det.activePort
                if (activePort != null) {
                    detectedLlamafilePort = activePort
                    val curPortText = if (::topServerPortInput.isInitialized) topServerPortInput.text.toString().trim() else ""
                    if (curPortText.isEmpty() || curPortText == "8080") {
                        setPortInput(activePort)
                    } else {
                        serverPort = activePort
                    }
                }
                val displayPort = activePort ?: detectedLlamafilePort ?: currentServerPort()
                val ipLabel = det.primaryLanIp ?: "sem Wi-Fi/Hotspot"
                val allIps = if (det.lanIps.isNotEmpty()) det.lanIps.joinToString(", ") else "127.0.0.1"
                val extraPorts = det.listeningPorts.filter { it != activePort }
                val extraSuffix = if (extraPorts.isNotEmpty()) " | Outras portas: ${extraPorts.joinToString(",")}" else ""
                val bestHost = if (det.primaryLanIp != null && (det.lanReachable || exposeLan || LlamaProgrammerService.isForwarderRunning)) {
                    det.primaryLanIp
                } else {
                    "127.0.0.1"
                }
                val bestUrl = "http://$bestHost:$displayPort"

                if (::btnStartServer.isInitialized) {
                    btnStartServer.text = "Executar Selecionado (:$displayPort)"
                }
                if (::btnOpenBrowser.isInitialized) {
                    btnOpenBrowser.text = "Abrir no Navegador (:$displayPort)"
                }
                if (::brainWebUrlInput.isInitialized) {
                    val curUrl = brainWebUrlInput.text.toString().trim()
                    if (curUrl.isEmpty() || curUrl.startsWith("http://127.0.0.1:") || curUrl == lastAutoDetectedUrl) {
                        brainWebUrlInput.setText(bestUrl)
                    }
                }
                lastAutoDetectedUrl = bestUrl

                if (::detectedEndpointText.isInitialized) {
                    val statusTag = when {
                        activePort != null && det.lanReachable -> "ATIVO NA REDE (${det.source})"
                        activePort != null -> "ATIVO LOCAL (${det.source})"
                        else -> "llamafile offline (porta $displayPort)"
                    }
                    detectedEndpointText.setTextColor(
                        Color.parseColor(if (activePort != null) "#6EE7B7" else "#93C5FD")
                    )
                    detectedEndpointText.text =
                        "IP celular: $ipLabel ($allIps)\n" +
                        "Porta llamafile: :$displayPort · $statusTag$extraSuffix\n" +
                        "URL: ${det.summaryUrl}"
                }

                refreshLanStatus(det)

                if (showToast) {
                    val msg = if (activePort != null) {
                        "Detectado! IP $ipLabel | llamafile na porta :$activePort"
                    } else {
                        "IP do celular: $ipLabel · Nenhum llamafile ativo ainda (padrão :$displayPort)"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun copyDetectedEndpointUrl() {
        Thread {
            val det = EndpointDetector(this).detectLlamafileEndpoint(currentServerPort())
            val port = det.activePort ?: detectedLlamafilePort ?: currentServerPort()
            val host = det.primaryLanIp ?: "127.0.0.1"
            val url = "http://$host:$port"
            runOnUiThread {
                if (::brainWebUrlInput.isInitialized) brainWebUrlInput.setText(url)
                lastAutoDetectedUrl = url
                runCatching {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("llamafile_endpoint", url))
                }
                refreshDetectedEndpointAsync(showToast = false)
                Toast.makeText(this, "Endpoint definido e copiado: $url", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun toggleLanPortForwarder() {
        if (LlamaProgrammerService.isForwarderRunning) {
            LlamaProgrammerService.stopPortForwarder(this)
            Toast.makeText(this, "Porta fechada na rede LAN.", Toast.LENGTH_SHORT).show()
            topLanStatusText.postDelayed({
                refreshBackgroundBanner()
                refreshDetectedEndpointAsync(showToast = false)
            }, 200)
            return
        }
        Toast.makeText(this, "Detectando IP do celular e porta do llamafile...", Toast.LENGTH_SHORT).show()
        Thread {
            val det = EndpointDetector(this).detectLlamafileEndpoint(currentServerPort())
            val port = det.activePort ?: currentServerPort()
            val ip = det.primaryLanIp ?: "127.0.0.1"
            val lanUrl = "http://$ip:$port"
            runOnUiThread {
                detectedLlamafilePort = det.activePort
                setPortInput(port)
                setExposeLanChecked(true)
                LlamaProgrammerService.startPortForwarder(this, port, port)
                if (::brainWebUrlInput.isInitialized) {
                    brainWebUrlInput.setText(lanUrl)
                    lastAutoDetectedUrl = lanUrl
                }
                runCatching {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("lan_url", lanUrl))
                }
                Toast.makeText(this, "Porta $port exposta na rede! URL copiada: $lanUrl", Toast.LENGTH_LONG).show()
                topLanStatusText.postDelayed({
                    refreshBackgroundBanner()
                    refreshDetectedEndpointAsync(showToast = false)
                }, 250)
            }
        }.start()
    }

    private fun startLlamafileServer() {
        val runMode = nativeRunModes.getOrNull(selectedRunModeIndex)?.mode ?: "termux_llama_server"
        val (modelName, outputName) = resolveTargetNames()
        val selectedActual = selectedDownloadedFile?.takeIf { it.exists() }
        val packagedLlamafile = if (selectedActual != null && selectedActual.name.endsWith(".llamafile", true)) {
            selectedActual
        } else {
            File(brainsDir, outputName)
        }
        val engineBin = File(brainsDir, "llamafile")
        val ggufFile = if (selectedActual != null && selectedActual.name.endsWith(".gguf", true)) {
            selectedActual
        } else {
            File(modelsDir, modelName)
        }
        val portVal = currentServerPort()
        val bindHost = if (exposeLan) LlamaServerContract.LAN_HOST else LlamaServerContract.LOCAL_HOST
        val baseUrl = brainWebUrlInput.text.toString().trim().ifEmpty { "http://127.0.0.1:$portVal" }

        brainProgress.visibility = View.VISIBLE
        brainProgress.isIndeterminate = true
        brainStatusText.text = if (runMode == "llamafile_sh") {
            "Iniciando .llamafile nativo: sh ./$outputName --server ($bindHost:$portVal)..."
        } else {
            "Verificando/iniciando llama-server nativo :$portVal ..."
        }

        Thread {
            if (checkServerHealth(baseUrl)) {
                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    brainStatusText.text = "Servidor já está ativo em $baseUrl!"
                    refreshBackgroundBanner()
                }
                return@Thread
            }

            if (isTermuxInstalled() &&
                ContextCompat.checkSelfPermission(this, TERMUX_PERMISSION) == PackageManager.PERMISSION_GRANTED
            ) {
                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    brainStatusText.text = if (runMode == "llamafile_sh") {
                        "Chamando Termux para executar sh ./$outputName --server..."
                    } else {
                        "Chamando Termux para iniciar llama-server ARM64 nativo (:$portVal)..."
                    }
                    dispatchTermuxRunCommand(buildTermuxSetupAndRunCommand())
                }
                return@Thread
            }

            val hw = hardwareOptions.getOrNull(selectedHardwareIndex) ?: hardwareOptions[0]
            val threads = resolveThreadsCount()
            val ctxSize = resolveContextSize()

            val cmd: List<String>? = when {
                packagedLlamafile.exists() -> buildList {
                    add("sh")
                    add(packagedLlamafile.absolutePath)
                    add("--server")
                    add("--nobrowser")
                    add("--host")
                    add(bindHost)
                    add("--port")
                    add(portVal.toString())
                    add("--threads")
                    add(threads.toString())
                    add("--ctx-size")
                    add(ctxSize.toString())
                    if (useMlock) add("--mlock")
                    if (useNoMmap) add("--no-mmap")
                }
                engineBin.exists() && ggufFile.exists() -> buildList {
                    add("sh")
                    add(engineBin.absolutePath)
                    add("-m")
                    add(ggufFile.absolutePath)
                    add("--ctx-size")
                    add(ctxSize.toString())
                    add("-n")
                    add("512")
                    add("--threads")
                    add(threads.toString())
                    add("--gpu")
                    add(hw.backend)
                    add("-ngl")
                    add(hw.gpuLayers.toString())
                    if (useMlock) add("--mlock")
                    if (useNoMmap) {
                        add("--no-mmap")
                    } else {
                        add("--load-mode")
                        add("mmap")
                    }
                    add("--server")
                    add("--nobrowser")
                    add("--host")
                    add(bindHost)
                    add("--port")
                    add(portVal.toString())
                }
                else -> null
            }

            if (cmd == null) {
                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    brainStatusText.text = "Baixe primeiro (botão Baixar + Empacotar) ou execute via Termux."
                    showTermuxShDialog("Nenhum .llamafile/.gguf executável encontrado localmente ainda.")
                }
                return@Thread
            }

            try {
                LlamaProgrammerService.startServer(
                    this,
                    cmd,
                    packagedLlamafile.parentFile?.absolutePath ?: brainsDir.absolutePath,
                    outputName,
                    portVal
                )

                var online = false
                for (i in 0 until 24) {
                    Thread.sleep(500)
                    if (checkServerHealth(baseUrl)) {
                        online = true
                        break
                    }
                    if (i >= 4 && !LlamaProgrammerService.isServerRunning) break
                }

                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    refreshBackgroundBanner()
                    if (online) {
                        brainStatusText.text = "Servidor ativo em 2º plano ($baseUrl)! Pode minimizar ou expor na LAN."
                        Toast.makeText(this, "Servidor ativo na porta $portVal!", Toast.LENGTH_SHORT).show()
                        refreshDetectedEndpointAsync(showToast = false)
                    } else {
                        val detail = LlamaProgrammerService.recentLog.trim().ifEmpty {
                            "O Android bloqueou execução direta na pasta privada (SELinux noexec)."
                        }
                        brainStatusText.text = "Não foi possível abrir direto pelo APK: $detail"
                        showTermuxShDialog(detail)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    brainProgress.visibility = View.GONE
                    val msg = e.message ?: "Permission denied"
                    brainStatusText.text = "Execução local bloqueada ($msg). Use sh no Termux."
                    showTermuxShDialog(msg)
                }
            }
        }.start()
    }

    private fun openServerInBrowser() {
        val raw = brainWebUrlInput.text.toString().trim()
        val parsed = try { URL(raw) } catch (_: Exception) { null }
        if (parsed == null || (parsed.protocol != "http" && parsed.protocol != "https")) {
            Toast.makeText(this, "Informe uma URL http:// ou https:// válida.", Toast.LENGTH_SHORT).show()
            return
        }
        val targetUrl = parsed.toString()
        val urlPort = if (parsed.port > 0) parsed.port else currentServerPort()
        Thread {
            val isOnline = checkServerHealth(targetUrl)
            runOnUiThread {
                if (isOnline) {
                    launchBrowserIntent(targetUrl)
                } else {
                    val (_, outputName) = resolveTargetNames()
                    AlertDialog.Builder(this)
                        .setTitle("Servidor offline em :$urlPort")
                        .setMessage(
                            "Ainda não há resposta em $targetUrl.\n\n" +
                            "Recomendado iniciar com:\nsh ./$outputName --server\n\n" +
                            "O que deseja fazer?"
                        )
                        .setPositiveButton("Iniciar Servidor") { _, _ -> startLlamafileServer() }
                        .setNeutralButton("Comando Termux") { _, _ -> showTermuxShDialog(null) }
                        .setNegativeButton("Abrir Mesmo Assim") { _, _ -> launchBrowserIntent(targetUrl) }
                        .show()
                }
            }
        }.start()
    }

    private fun launchBrowserIntent(urlStr: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlStr)))
        } catch (_: Exception) {
            Toast.makeText(this, "Nenhum navegador encontrado no aparelho.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showTermuxShDialog(reason: String?) {
        val (modelName, outputName) = resolveTargetNames()
        val fullCmd = buildTermuxSetupAndRunCommand()
        val quickCmd = resolveQuickShCommand(modelName, outputName)
        runCatching {
            File(brainsDir, "run_server.sh").writeText("#!/system/bin/sh\n" + fullCmd + "\n")
        }
        val message = buildString {
            if (!reason.isNullOrBlank()) {
                appendLine("Motivo: $reason")
                appendLine()
            }
            appendLine("Execução nativa ARM64 no Termux (sem PRoot/ptrace): destrava allow-external-apps=true, localiza seu .gguf/.llamafile e inicia llama-server na porta ${currentServerPort()}.")
            appendLine()
            appendLine("Comando pronto:")
            appendLine(quickCmd)
        }

        AlertDialog.Builder(this)
            .setTitle("Iniciar no Termux (:${currentServerPort()})")
            .setMessage(message)
            .setPositiveButton("Copiar + Abrir Termux") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("llamafile_full", fullCmd))
                val launch = packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
                if (launch != null) startActivity(launch)
                Toast.makeText(this, "Comando completo copiado! Cole no Termux.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun isTermuxInstalled(): Boolean {
        return try {
            packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun refreshTermuxStatus() {
        val installed = isTermuxInstalled()
        val hasPerm = ContextCompat.checkSelfPermission(this, TERMUX_PERMISSION) == PackageManager.PERMISSION_GRANTED
        val (_, outputName) = resolveTargetNames()
        termuxStatusText.text = when {
            !installed -> "Termux (com.termux) não encontrado. Instale pelo GitHub oficial (GPLv3) para rodar llama-server ARM64 nativo."
            hasPerm -> "Termux detectado · Permissão RUN_COMMAND ativa! Pronto para iniciar $outputName (:${currentServerPort()}) sem PRoot."
            else -> "Termux detectado · Se o Android negar RUN_COMMAND, use 'Copiar + Abrir Termux'."
        }
    }

    private fun copyCommandToClipboard(label: String, commandText: String) {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, commandText))
        }
        runCatching {
            File(brainsDir, "run_server.sh").writeText("#!/system/bin/sh\n" + commandText + "\n")
        }
    }

    private fun openAppPermissionsSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Abra Configurações > Apps > Llama Programmer > Permissões.", Toast.LENGTH_LONG).show()
        }
    }

    private fun runLlamafileInTermux() {
        val fullCmd = buildTermuxSetupAndRunCommand()
        copyCommandToClipboard("llamafile_full", fullCmd)
        if (!isTermuxInstalled()) {
            AlertDialog.Builder(this)
                .setTitle("Termux não instalado")
                .setMessage(
                    "O Termux (GPLv3 · github.com/termux) não está instalado neste aparelho.\n\n" +
                    "O comando já foi copiado para iniciar em velocidade nativa sem PRoot."
                )
                .setPositiveButton("Baixar Termux (GitHub)") { _, _ ->
                    launchBrowserIntent("https://github.com/termux/termux-app/releases")
                }
                .setNegativeButton("Fechar", null)
                .show()
            return
        }

        if (ContextCompat.checkSelfPermission(this, TERMUX_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            pendingTermuxCmd = fullCmd
            ActivityCompat.requestPermissions(this, arrayOf(TERMUX_PERMISSION), REQUEST_TERMUX_PERMISSION)
            return
        }
        dispatchTermuxRunCommand(fullCmd)
    }

    private fun showTermuxPermissionHelpDialog(scriptText: String) {
        copyCommandToClipboard("llamafile_full", scriptText)
        termuxOutputText.text =
            "Permissão RUN_COMMAND negada pelo Android.\n" +
            "O script completo foi COPIADO e salvo em LlamaProgrammer/.brains/run_server.sh."
        AlertDialog.Builder(this)
            .setTitle("Termux: Comando Copiado")
            .setMessage(
                "O Android bloqueou a chamada automática RUN_COMMAND:\n\n" +
                "• O comando completo já está COPIADO! Toque em 'Abrir Termux e Colar'.\n" +
                "• Ou libere 'Run commands in Termux environment' nas permissões do app."
            )
            .setPositiveButton("Abrir Termux e Colar") { _, _ ->
                copyCommandToClipboard("llamafile_full", scriptText)
                packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)?.let { startActivity(it) }
                Toast.makeText(this, "Cole no Termux e dê Enter!", Toast.LENGTH_LONG).show()
            }
            .setNeutralButton("Abrir Permissões") { _, _ -> openAppPermissionsSettings() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun dispatchTermuxRunCommand(scriptText: String) {
        copyCommandToClipboard("llamafile_full", scriptText)
        try {
            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName(TERMUX_PACKAGE, TERMUX_SERVICE)
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", scriptText))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            termuxOutputText.text = "Comando enviado ao Termux (RUN_COMMAND)!\nAguarde alguns segundos e toque em 'Detectar IP + Porta' ou 'Abrir no Navegador'."
            Toast.makeText(this, "Executando servidor nativo no Termux!", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            val unlockCmd = buildTermuxUnlockPrefix()
            termuxOutputText.text =
                "Termux bloqueou apps externos (allow-external-apps).\n" +
                "O script completo foi COPIADO! Cole no Termux uma vez:\n$unlockCmd"
            AlertDialog.Builder(this)
                .setTitle("Liberar + Rodar no Termux")
                .setMessage(
                    "O Termux exige 'allow-external-apps=true' (configuração única).\n\n" +
                    "O comando completo JÁ FOI COPIADO. Toque em 'Abrir Termux e Colar' e aperte Enter lá!"
                )
                .setPositiveButton("Abrir Termux e Colar") { _, _ ->
                    copyCommandToClipboard("llamafile_full", scriptText)
                    packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)?.let { startActivity(it) }
                    Toast.makeText(this, "Comando completo copiado! Cole no Termux.", Toast.LENGTH_LONG).show()
                }
                .setNeutralButton("Abrir Permissões") { _, _ -> openAppPermissionsSettings() }
                .setNegativeButton("Fechar", null)
                .show()
        } catch (e: Exception) {
            termuxOutputText.text = "Falha ao chamar Termux (${e.message}). Comando copiado para colar manualmente."
            showTermuxShDialog(e.message)
        }
    }

    private fun openOrUnlockTermux() {
        val fullCmd = buildTermuxSetupAndRunCommand()
        copyCommandToClipboard("llamafile_full", fullCmd)
        val launch = packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
        if (launch != null) {
            startActivity(launch)
            Toast.makeText(this, "Script completo (destravar + rodar :${currentServerPort()}) copiado! Cole no Termux.", Toast.LENGTH_LONG).show()
        } else {
            launchBrowserIntent("https://github.com/termux/termux-app/releases")
        }
    }

    private fun killTermuxLlamaServer() {
        LlamaProgrammerService.stopServerOnly(this)
        val killCmd = "pkill -9 -f 'llama-server|llama_server|llamafile' || pkill -f llama-server || true; echo 'Servidor llama-server encerrado.'"
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("pkill_llama_server", "pkill -f llama-server"))
        }
        val hasPerm = isTermuxInstalled() &&
            ContextCompat.checkSelfPermission(this, TERMUX_PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            try {
                val intent = Intent("com.termux.RUN_COMMAND").apply {
                    setClassName(TERMUX_PACKAGE, TERMUX_SERVICE)
                    putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                    putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", killCmd))
                    putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                    putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                    putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                termuxOutputText.text = "Comando pkill -f llama-server enviado ao Termux!"
                Toast.makeText(this, "pkill -f llama-server enviado ao Termux!", Toast.LENGTH_SHORT).show()
                refreshBackgroundBanner()
                return
            } catch (_: Exception) {}
        }
        termuxOutputText.text = "Comando 'pkill -f llama-server' copiado! Cole no Termux se ele estiver rodando."
        AlertDialog.Builder(this)
            .setTitle("Encerrar llama-server (Termux)")
            .setMessage("O servidor local do app foi parado e o comando:\n\npkill -f llama-server\n\nfoi COPIADO. Deseja abrir o Termux para colar?")
            .setPositiveButton("Abrir Termux e Colar") { _, _ ->
                packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)?.let { startActivity(it) }
                Toast.makeText(this, "Cole 'pkill -f llama-server' no Termux.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Fechar", null)
            .show()
        refreshBackgroundBanner()
    }

    private fun installTermuxLlamaServer() {
        val unlockPrefix = buildTermuxUnlockPrefix()
        val installCmd =
            "$unlockPrefix; pkg update -y && pkg install -y llama-cpp curl unzip && llama-server --version || true"
        copyCommandToClipboard("termux_llama_cpp", installCmd)
        if (isTermuxInstalled() &&
            ContextCompat.checkSelfPermission(this, TERMUX_PERMISSION) == PackageManager.PERMISSION_GRANTED
        ) {
            dispatchTermuxRunCommand(installCmd)
            return
        }
        packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)?.let { startActivity(it) }
        termuxOutputText.text = "Comando para instalar llama-server nativo ARM64 no Termux foi copiado!"
        Toast.makeText(this, "Comando pkg install llama-cpp copiado! Cole no Termux.", Toast.LENGTH_LONG).show()
    }

    private fun runLocalShellCommand() {
        val cmd = termuxCommandInput.text.toString().trim()
        if (cmd.isEmpty()) return
        termuxOutputText.text = "$ $cmd\nExecutando..."
        Thread {
            try {
                val proc = ProcessBuilder("sh", "-c", cmd)
                    .directory(appRootDir)
                    .redirectErrorStream(true)
                    .start()
                val out = proc.inputStream.bufferedReader().readText()
                val exit = proc.waitFor()
                runOnUiThread {
                    termuxOutputText.text = "$ $cmd (exit $exit)\n" + out.ifBlank { "(sem saída)" }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    termuxOutputText.text = "Erro shell: ${e.message}"
                }
            }
        }.start()
    }
}
